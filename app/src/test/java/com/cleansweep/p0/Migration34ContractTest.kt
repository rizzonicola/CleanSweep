/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import androidx.sqlite.db.SupportSQLiteDatabase
import com.cleansweep.data.db.CleanSweepDatabase
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contratto SQL di MIGRATION_3_4 eseguibile su JVM senza Robolectric ne'
 * room-testing (nessuno dei due e' dichiarato): un proxy registra ogni
 * execSQL e il test verifica le proprieta' che rendono la migrazione
 * sicura su un DB v3 reale.
 *
 * NON sostituisce la prova strumentata con MigrationTestHelper su un DB
 * v3 vero (specifica in androidTest/Migration34Spec.md): qui si prova
 * che le statement emesse sono quelle giuste e idempotenti, non che
 * SQLite le accetti contro lo schema storico.
 *
 * Mutazioni da uccidere: drop della tabella col nome sbagliato (il bug
 * originale 2->3), indice legacy index_media_item_refs_groupId non
 * droppato (crash Room a ogni upgrade), spelling summary non allineato,
 * indice unico refs creato senza dedupe preventiva (crash su duplicati
 * esistenti), indice mancante, statement non idempotente che rompe un
 * re-run.
 */
class Migration34ContractTest {

    private fun registraSql(blocco: (SupportSQLiteDatabase) -> Unit): List<String> {
        val sql = mutableListOf<String>()
        val handler = java.lang.reflect.InvocationHandler { _, method, args ->
            if (method.name == "execSQL") {
                sql.add(args[0] as String)
            }
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                else -> null
            }
        }
        val db = Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler
        ) as SupportSQLiteDatabase
        blocco(db)
        return sql.map { it.replace(Regex("\\s+"), " ").trim() }
    }

    @Test
    fun `versioni migrazioni coerenti con database v4`() {
        assertEquals(1, CleanSweepDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, CleanSweepDatabase.MIGRATION_1_2.endVersion)
        assertEquals(2, CleanSweepDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, CleanSweepDatabase.MIGRATION_2_3.endVersion)
        assertEquals(3, CleanSweepDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, CleanSweepDatabase.MIGRATION_3_4.endVersion)
    }

    @Test
    fun `migrazione 3-4 rimuove orfane allinea spelling e deduplica prima indice unico`() {
        val sql = registraSql { CleanSweepDatabase.MIGRATION_3_4.migrate(it) }

        // Entrambe le spelling della tabella orfana, idempotenti.
        assertTrue(sql.contains("DROP TABLE IF EXISTS similar_group_cache"))
        assertTrue(sql.contains("DROP TABLE IF EXISTS similar_groups"))

        // Indice legacy v1-v3 non piu' dichiarato dall'entity v4: senza
        // questo drop Room valida lo schema post-migrazione e crasha a
        // ogni upgrade con DB esistente (P0 review). Statement esatto:
        // il nome e' prefisso dell'indice unico nuovo, un contains sul
        // solo nome passerebbe anche senza il drop.
        val idxDropLegacy = sql.indexOf("DROP INDEX IF EXISTS index_media_item_refs_groupId")
        assertTrue("drop indice legacy presente", idxDropLegacy >= 0)

        // Summary legacy allineato allo spelling dell'entity.
        assertTrue(
            sql.any {
                it.startsWith("UPDATE scan_result_groups SET groupType = 'SUMMARY_UNSCANNABLE'") &&
                    it.contains("WHERE groupType = 'UNSCANNABLE_SUMMARY'")
            }
        )

        // Refs orfane via, duplicati via, PRIMA dell'indice unico.
        val idxOrfane = sql.indexOfFirst {
            it.startsWith("DELETE FROM media_item_refs WHERE groupId NOT IN")
        }
        val idxDedupe = sql.indexOfFirst {
            it.contains("SELECT MIN(id) FROM media_item_refs GROUP BY groupId, mediaItemId")
        }
        val idxUnico = sql.indexOfFirst {
            it.startsWith("CREATE UNIQUE INDEX") &&
                it.contains("index_media_item_refs_groupId_mediaItemId")
        }
        assertTrue("delete refs orfane presente", idxOrfane >= 0)
        assertTrue("dedupe refs presente", idxDedupe >= 0)
        assertTrue("indice unico presente", idxUnico >= 0)
        assertTrue("dedupe prima dell'indice unico", idxDedupe < idxUnico)
        assertTrue("orfane prima dell'indice unico", idxOrfane < idxUnico)
        assertTrue("drop legacy prima dell'indice unico", idxDropLegacy < idxUnico)
    }

    @Test
    fun `migrazione 3-4 crea tutti gli indici cache idempotenti`() {
        val sql = registraSql { CleanSweepDatabase.MIGRATION_3_4.migrate(it) }
        val attesi = listOf(
            "index_file_signature_cache_size_hash ON file_signature_cache (size, hash)",
            "index_phash_cache_size_p_hash ON phash_cache (size, p_hash)",
            "index_folder_details_cache_name ON folder_details_cache (name)",
            "index_scan_result_groups_scopeType_groupType_timestamp " +
                "ON scan_result_groups (scopeType, groupType, timestamp)",
            "index_media_item_refs_mediaItemId ON media_item_refs (mediaItemId)",
            "index_unreadable_file_cache_lastModified ON unreadable_file_cache (lastModified)",
            "index_similarity_denials_pathA ON similarity_denials (pathA)",
            "index_similarity_denials_pathB ON similarity_denials (pathB)"
        )
        for (indice in attesi) {
            assertTrue(
                "indice mancante: $indice",
                sql.any { it.startsWith("CREATE INDEX IF NOT EXISTS $indice") }
            )
        }
        // Ogni CREATE/DROP deve essere re-runnable.
        for (statement in sql) {
            if (statement.startsWith("CREATE INDEX") ||
                statement.startsWith("CREATE UNIQUE INDEX")
            ) {
                assertTrue("non idempotente: $statement", statement.contains("IF NOT EXISTS"))
            }
            if (statement.startsWith("DROP TABLE") || statement.startsWith("DROP INDEX")) {
                assertTrue("non idempotente: $statement", statement.contains("IF EXISTS"))
            }
        }
    }

    @Test
    fun `migrazione 3-4 non tocca dati utente similarity_denials`() {
        val sql = registraSql { CleanSweepDatabase.MIGRATION_3_4.migrate(it) }
        val distruttiveSuDenials = sql.filter {
            (it.startsWith("DELETE") || it.startsWith("DROP") || it.startsWith("UPDATE")) &&
                it.contains("similarity_denials")
        }
        assertTrue(
            "similarity_denials e' dato utente, solo indici: $distruttiveSuDenials",
            distruttiveSuDenials.isEmpty()
        )
    }

    @Test
    fun `migrazione 2-3 droppa tabella col nome storico giusto`() {
        val sql = registraSql { CleanSweepDatabase.MIGRATION_2_3.migrate(it) }
        assertTrue(sql.any { it.startsWith("CREATE TABLE IF NOT EXISTS similarity_denials") })
        assertTrue(
            "nome storico da schemi 1/2.json, non similar_groups",
            sql.contains("DROP TABLE IF EXISTS similar_group_cache")
        )
    }
}
