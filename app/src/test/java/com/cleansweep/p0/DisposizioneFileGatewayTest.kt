/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.data.disposizione.AmbitoPurge
import com.cleansweep.data.disposizione.ConfermaDefinitiva
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.FileRef
import com.cleansweep.data.disposizione.FolderRef
import com.cleansweep.data.disposizione.Impronta
import com.cleansweep.data.disposizione.Modo
import com.cleansweep.data.disposizione.Origine
import com.cleansweep.data.disposizione.PolicyCollisione
import com.cleansweep.data.disposizione.TrashId
import com.cleansweep.data.disposizione.toFileRef
import java.io.File
import java.nio.file.Files
import java.util.Properties
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Gateway disposizione contro la logica REALE, su filesystem temporaneo.
 *
 * Seam usato: costruttore interno di [DisposizioneFileImpl] con
 * context=null (niente MediaStore/scansione), trash dir e radici
 * iniettate nella temp dir. [DisposizioneFileImpl.disponiSync] evita il
 * Log Android della variante suspend, non disponibile su JVM senza
 * returnDefaultValues; invarianti ed esiti sono gli stessi.
 *
 * Mutazioni che la suite deve uccidere: bypass cestino, overwrite in
 * restore/move, purge che conta senza cancellare, symlink seguito fuori
 * radice, alias del keeper cancellato, impronta non riverificata.
 */
class DisposizioneFileGatewayTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root.canonicalFile
    private val trashDir: File get() = File(root, DisposizioneFileImpl.NOME_TRASH_DIR)

    private fun gateway(retentionGiorni: Int = 30) = DisposizioneFileImpl(
        context = null,
        trashDirProvider = { trashDir },
        radiciProvider = { listOf(root) },
        retentionGiorni = retentionGiorni
    )

    private fun fileIn(dir: File, name: String, content: String): File =
        File(dir, name).apply { parentFile?.mkdirs(); writeText(content) }

    /**
     * Meta sidecar scritta a mano nel formato Properties del gateway, per
     * simulare crash a meta' journal / meta manomessa senza seam di
     * produzione aggiuntivi.
     */
    private fun scriviMetaManuale(
        id: String,
        originalPath: String,
        nomeFile: String,
        sizeBytes: Long,
        eliminatoIlMillis: Long,
        scadeIlMillis: Long?,
        stato: String
    ) {
        trashDir.mkdirs()
        val proprieta = Properties().apply {
            setProperty("originalPath", originalPath)
            setProperty("nomeFile", nomeFile)
            setProperty("sizeBytes", sizeBytes.toString())
            setProperty("isDirectory", "false")
            setProperty("eliminatoIlMillis", eliminatoIlMillis.toString())
            if (scadeIlMillis != null) setProperty("scadeIlMillis", scadeIlMillis.toString())
            setProperty("origine", Origine.MANUALE.name)
            setProperty("stato", stato)
        }
        File(trashDir, "$id.meta").outputStream().use { proprieta.store(it, null) }
    }

    private fun cestina(gw: DisposizioneFileImpl, file: File): Esito.Fatto {
        val esiti = gw.disponiSync(listOf(file.toFileRef()), Modo.Cestino(Origine.MANUALE))
        val esito = esiti.single()
        assertTrue("atteso Fatto, ottenuto $esito", esito is Esito.Fatto)
        return esito as Esito.Fatto
    }

    @Test
    fun `trash osserva restore roundtrip conserva contenuto e svuota elenco`() = runBlocking {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "contenuto originale")

        val fatto = cestina(gw, foto)

        assertFalse("originale spostato, non copiato", foto.exists())
        assertNotNull(fatto.trashId)
        val elenco = gw.osservaCestino().first()
        assertEquals(1, elenco.size)
        assertEquals("foto.jpg", elenco.single().nomeFile)
        assertEquals("contenuto originale".length.toLong(), elenco.single().sizeBytes)
        assertEquals(Origine.MANUALE, elenco.single().origine)
        assertTrue(elenco.single().scadeIlMillis > elenco.single().eliminatoIlMillis)

        val ripristino = gw.ripristina(listOf(fatto.trashId!!)).single()

        assertTrue(ripristino is Esito.Fatto)
        assertEquals("contenuto originale", foto.readText())
        assertTrue(gw.osservaCestino().first().isEmpty())
    }

    @Test
    fun `restore con collisione rifiuta conserva cestino e file esistente`() = runBlocking {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "versione cestinata")
        val fatto = cestina(gw, foto)
        fileIn(File(root, "DCIM"), "foto.jpg", "nuova versione da non perdere")

        val esito = gw.ripristina(listOf(fatto.trashId!!), PolicyCollisione.RIFIUTA).single()

        assertTrue("atteso Conflitto, ottenuto $esito", esito is Esito.Conflitto)
        assertEquals("nuova versione da non perdere", foto.readText())
        assertEquals("entry resta nel cestino", 1, gw.osservaCestino().first().size)
    }

    @Test
    fun `restore con rinomina crea nome libero senza sovrascrivere`() = runBlocking {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "versione cestinata")
        val fatto = cestina(gw, foto)
        fileIn(File(root, "DCIM"), "foto.jpg", "nuova versione")

        val esito = gw.ripristina(listOf(fatto.trashId!!), PolicyCollisione.RINOMINA).single()

        assertTrue(esito is Esito.Fatto)
        assertEquals("nuova versione", foto.readText())
        val rinominato = File(root, "DCIM/foto (1).jpg")
        assertEquals("versione cestinata", rinominato.readText())
        assertTrue(gw.osservaCestino().first().isEmpty())
    }

    @Test
    fun `purge selezionati rimuove solo quelli e conta byte veri`() = runBlocking {
        val gw = gateway()
        val a = cestina(gw, fileIn(File(root, "DCIM"), "a.jpg", "12345"))
        cestina(gw, fileIn(File(root, "DCIM"), "b.jpg", "1234567"))

        val report = gw.svuota(AmbitoPurge.Selezionati(listOf(a.trashId!!)))

        assertEquals(1, report.rimossi)
        assertEquals(5L, report.byteLiberati)
        assertTrue(report.falliti.isEmpty())
        val restanti = gw.osservaCestino().first()
        assertEquals(listOf("b.jpg"), restanti.map { it.nomeFile })
    }

    @Test
    fun `purge tutto svuota e purge scaduti rispetta retention`() = runBlocking {
        val gw = gateway(retentionGiorni = 30)
        cestina(gw, fileIn(File(root, "DCIM"), "a.jpg", "x"))

        val scaduti = gw.svuota(AmbitoPurge.Scaduti)
        assertEquals("niente scaduto con retention 30gg", 0, scaduti.rimossi)
        assertEquals(1, gw.osservaCestino().first().size)

        val tutto = gw.svuota(AmbitoPurge.Tutto)
        assertEquals(1, tutto.rimossi)
        assertTrue(gw.osservaCestino().first().isEmpty())
        // Payload e meta spariti davvero, non solo conteggiati. Resta solo
        // .nomedia, creato dal gateway per tenere il cestino fuori dalla
        // galleria: non e' un residuo da purgare.
        assertEquals(
            listOf(".nomedia"),
            trashDir.listFiles().orEmpty().map { it.name }.sorted()
        )
    }

    @Test
    fun `purge scaduti rimuove entry oltre retention`() = runBlocking {
        // Retention negativa = scadenza gia' passata al momento del trash.
        val gw = gateway(retentionGiorni = -1)
        cestina(gw, fileIn(File(root, "DCIM"), "vecchia.jpg", "x"))

        val report = gw.svuota(AmbitoPurge.Scaduti)

        assertEquals(1, report.rimossi)
        assertTrue(gw.osservaCestino().first().isEmpty())
    }

    @Test
    fun `symlink a file fuori radice rifiutato e sentinella intatta`() {
        val gw = gateway()
        val fuori = tmp.newFolder("fuori").canonicalFile
        // La sentinella sta in una seconda temp root fuori dall'allowlist:
        // la simuliamo con una cartella sorella non inclusa nelle radici.
        val sentinella = fileIn(fuori, "sentinella.txt", "non toccare")
        val link = File(root, "DCIM/link.jpg").apply { parentFile?.mkdirs() }
        val creato = runCatching {
            Files.createSymbolicLink(link.toPath(), sentinella.toPath())
        }.isSuccess
        assumeTrue("filesystem senza symlink", creato)

        // Radici = solo root/DCIM: sentinella fuori, link dentro.
        val gwStretto = DisposizioneFileImpl(
            context = null,
            trashDirProvider = { trashDir },
            radiciProvider = { listOf(File(root, "DCIM")) }
        )
        val esito = gwStretto.disponiSync(
            listOf(FileRef.SuDisco(link.path, Impronta(sentinella.length(), 0, false))),
            Modo.Cestino(Origine.MANUALE)
        ).single()

        assertTrue("atteso Rifiutato.Symlink, ottenuto $esito", esito is Esito.Rifiutato.Symlink)
        assertEquals("non toccare", sentinella.readText())
        assertTrue(Files.isSymbolicLink(link.toPath()))
    }

    @Test
    fun `alias symlink del keeper non lo cancella`() {
        val gw = gateway()
        val keeper = fileIn(File(root, "DCIM"), "keeper.jpg", "copia da tenere")
        val duplicato = fileIn(File(root, "Download"), "keeper.jpg", "copia da tenere")
        val alias = File(root, "Download/alias-keeper.jpg")
        val creato = runCatching {
            Files.createSymbolicLink(alias.toPath(), keeper.toPath())
        }.isSuccess
        assumeTrue("filesystem senza symlink", creato)

        // Batch delete duplicati: duplicato vero + alias del keeper.
        val esiti = gw.disponiSync(
            listOf(
                duplicato.toFileRef(),
                FileRef.SuDisco(alias.path, Impronta(keeper.length(), 0, false))
            ),
            Modo.Cestino(Origine.DUPLICATI)
        )

        assertTrue(esiti[0] is Esito.Fatto)
        assertTrue(
            "alias deve essere rifiutato, ottenuto ${esiti[1]}",
            esiti[1] is Esito.Rifiutato.Symlink
        )
        assertEquals("keeper sopravvive", "copia da tenere", keeper.readText())
    }

    @Test
    fun `alias path normalizzato duplicato nel batch e GiaAssente`() {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "x")
        val alias = FileRef.SuDisco(
            File(root, "DCIM/./foto.jpg").path,
            Impronta(foto.length(), foto.lastModified(), false)
        )

        val esiti = gw.disponiSync(
            listOf(foto.toFileRef(), alias),
            Modo.Cestino(Origine.DUPLICATI)
        )

        assertTrue(esiti[0] is Esito.Fatto)
        assertTrue("secondo alias GiaAssente, ottenuto ${esiti[1]}", esiti[1] is Esito.GiaAssente)
    }

    @Test
    fun `fuori radici e radice stessa rifiutati`() {
        val gw = gateway()
        val fuori = fileIn(tmp.newFolder("esterno").canonicalFile, "x.jpg", "x")
        // tmp.newFolder sta sotto tmp.root: restringi le radici a DCIM.
        val gwStretto = DisposizioneFileImpl(
            context = null,
            trashDirProvider = { trashDir },
            radiciProvider = { listOf(File(root, "DCIM").apply { mkdirs() }) }
        )

        val esitoFuori = gwStretto.disponiSync(
            listOf(fuori.toFileRef()), Modo.Cestino(Origine.MANUALE)
        ).single()
        val esitoRadice = gwStretto.disponiSync(
            listOf(FileRef.SuDisco(File(root, "DCIM").path, Impronta(0, 0, true))),
            Modo.Cestino(Origine.MANUALE)
        ).single()

        assertTrue(esitoFuori is Esito.Rifiutato.FuoriRadici)
        assertTrue(esitoRadice is Esito.Rifiutato.RadiceStessa)
        assertTrue(fuori.exists())
    }

    @Test
    fun `impronta cambiata dopo scansione rifiutata`() {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "contenuto")
        val refStale = FileRef.SuDisco(
            foto.path,
            Impronta(sizeBytes = foto.length() + 100, mtimeMillis = 0, isDirectory = false)
        )

        val esito = gw.disponiSync(listOf(refStale), Modo.Cestino(Origine.DUPLICATI)).single()

        assertTrue(esito is Esito.Rifiutato.CambiatoDopoLaScansione)
        assertEquals("contenuto", foto.readText())
    }

    @Test
    fun `directory e figlio nello stesso batch figlio sovrapposto`() {
        val gw = gateway()
        val dir = File(root, "Album").apply { mkdirs() }
        val figlio = fileIn(dir, "foto.jpg", "x")

        val esiti = gw.disponiSync(
            listOf(dir.toFileRef(), figlio.toFileRef()),
            Modo.Cestino(Origine.MANUALE)
        )

        assertTrue(esiti[0] is Esito.Fatto)
        assertTrue(esiti[1] is Esito.Rifiutato.Sovrapposto)
    }

    @Test
    fun `definitiva solo con token e sposta collisione mai overwrite`() {
        val gw = gateway()
        val foto = fileIn(File(root, "DCIM"), "foto.jpg", "da eliminare")
        val esistente = fileIn(File(root, "Album"), "foto.jpg", "da tenere")

        val conflitto = gw.disponiSync(
            listOf(foto.toFileRef()),
            Modo.SpostaIn(FolderRef(File(root, "Album").path), PolicyCollisione.RIFIUTA)
        ).single()
        assertTrue(conflitto is Esito.Conflitto)
        assertEquals("da tenere", esistente.readText())
        assertTrue(foto.exists())

        val rinomina = gw.disponiSync(
            listOf(foto.toFileRef()),
            Modo.SpostaIn(FolderRef(File(root, "Album").path), PolicyCollisione.RINOMINA)
        ).single()
        assertTrue(rinomina is Esito.Fatto)
        assertEquals("da eliminare", File(root, "Album/foto (1).jpg").readText())

        val definitiva = gw.disponiSync(
            listOf(File(root, "Album/foto (1).jpg").toFileRef()),
            Modo.Definitiva(ConfermaDefinitiva.daDialogoUtente(Origine.MANUALE, "test"))
        ).single()
        assertTrue(definitiva is Esito.Fatto)
        assertFalse(File(root, "Album/foto (1).jpg").exists())
        assertEquals("da tenere", esistente.readText())
    }

    @Test
    fun `target dentro trash dir rifiutato e id restore invalido GiaAssente`() = runBlocking {
        val gw = gateway()
        val fatto = cestina(gw, fileIn(File(root, "DCIM"), "foto.jpg", "x"))
        val payload = File(trashDir, fatto.trashId!!.valore + ".payload")
        assertTrue(payload.exists())

        val esito = gw.disponiSync(listOf(payload.toFileRef()), Modo.Cestino(Origine.MANUALE)).single()
        assertTrue(esito is Esito.Rifiutato.FuoriRadici)
        assertTrue(payload.exists())

        val invalido = gw.ripristina(listOf(TrashId("../../etc/passwd"))).single()
        assertTrue(invalido is Esito.GiaAssente)
        val sconosciuto = gw.ripristina(
            listOf(TrashId("00000000-0000-0000-0000-000000000000"))
        ).single()
        assertTrue(sconosciuto is Esito.GiaAssente)
        assertEquals(1, gw.osservaCestino().first().size)
    }

    @Test
    fun `journal in transito con payload promosso completo e ripristinabile`() = runBlocking {
        // Crash dopo lo spostamento ma prima della finalizzazione del
        // journal: meta IN_TRANSITO + payload presente. La riconciliazione
        // deve promuovere a COMPLETO, mai perdere l'item.
        val gw = gateway()
        val id = UUID.randomUUID().toString()
        val ora = System.currentTimeMillis()
        trashDir.mkdirs()
        File(trashDir, "$id.payload").writeText("contenuto recuperato")
        scriviMetaManuale(
            id = id,
            originalPath = File(root, "DCIM/foto.jpg").path,
            nomeFile = "foto.jpg",
            sizeBytes = "contenuto recuperato".length.toLong(),
            eliminatoIlMillis = ora,
            scadeIlMillis = ora + 30L * 24 * 60 * 60 * 1000,
            stato = "IN_TRANSITO"
        )

        val elenco = gw.osservaCestino().first()

        assertEquals(1, elenco.size)
        assertEquals("foto.jpg", elenco.single().nomeFile)
        val proprieta = Properties().apply {
            File(trashDir, "$id.meta").inputStream().use { load(it) }
        }
        assertEquals("journal promosso", "COMPLETO", proprieta.getProperty("stato"))

        val esito = gw.ripristina(listOf(TrashId(id))).single()
        assertTrue(esito is Esito.Fatto)
        assertEquals("contenuto recuperato", File(root, "DCIM/foto.jpg").readText())
        assertTrue(gw.osservaCestino().first().isEmpty())
    }

    @Test
    fun `payload orfano senza meta recuperato visibile e ripristinabile`() = runBlocking {
        // Crash legacy payload->meta: payload senza sidecar non deve
        // restare invisibile/irrecuperabile; meta sintetizzata con
        // destinazione di recupero sotto la radice primaria.
        val gw = gateway()
        val id = UUID.randomUUID().toString()
        trashDir.mkdirs()
        File(trashDir, "$id.payload").writeText("orfano")

        val elenco = gw.osservaCestino().first()

        assertEquals(1, elenco.size)
        assertTrue(elenco.single().nomeFile.startsWith("File recuperato"))
        assertTrue("meta sintetizzata", File(trashDir, "$id.meta").exists())

        val esito = gw.ripristina(listOf(TrashId(id))).single()
        assertTrue(esito is Esito.Fatto)
        assertEquals("orfano", File(root, "cleansweep-recovered-$id").readText())
    }

    @Test
    fun `meta fantasma e temp residuo ripuliti in riconciliazione`() = runBlocking {
        // Journal scritto ma spostamento mai avvenuto (payload assente):
        // entry fantasma rimossa, temp meta residuo rimosso, elenco vuoto.
        val gw = gateway()
        val id = UUID.randomUUID().toString()
        val ora = System.currentTimeMillis()
        scriviMetaManuale(
            id = id,
            originalPath = File(root, "DCIM/mai-arrivata.jpg").path,
            nomeFile = "mai-arrivata.jpg",
            sizeBytes = 10,
            eliminatoIlMillis = ora,
            scadeIlMillis = ora + 30L * 24 * 60 * 60 * 1000,
            stato = "IN_TRANSITO"
        )
        val temp = File(trashDir, "$id.meta.tmp-${UUID.randomUUID()}").apply {
            writeText("residuo")
        }

        assertTrue(gw.osservaCestino().first().isEmpty())
        assertFalse("meta fantasma rimossa", File(trashDir, "$id.meta").exists())
        assertFalse("temp residuo rimosso", temp.exists())
    }

    @Test
    fun `meta senza scadenza non e immortale fallback eliminato piu retention`() = runBlocking {
        // scadeIlMillis mancante/corrotto: mai "non scade mai", fallback
        // eliminatoIlMillis + retention. Entry di 40 giorni con retention
        // 30 deve essere purgata come scaduta.
        // Via svuota(Scaduti) e non osserva/disponi: la purge opportunistica
        // logga con android.util.Log, non disponibile su JVM.
        val gw = gateway(retentionGiorni = 30)
        val id = UUID.randomUUID().toString()
        val quarantaGiorniFa = System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000
        trashDir.mkdirs()
        File(trashDir, "$id.payload").writeText("vecchio")
        scriviMetaManuale(
            id = id,
            originalPath = File(root, "DCIM/vecchia.jpg").path,
            nomeFile = "vecchia.jpg",
            sizeBytes = "vecchio".length.toLong(),
            eliminatoIlMillis = quarantaGiorniFa,
            scadeIlMillis = null,
            stato = "COMPLETO"
        )

        val report = gw.svuota(AmbitoPurge.Scaduti)

        assertEquals(1, report.rimossi)
        assertFalse(File(trashDir, "$id.payload").exists())
        assertFalse(File(trashDir, "$id.meta").exists())
    }
}
