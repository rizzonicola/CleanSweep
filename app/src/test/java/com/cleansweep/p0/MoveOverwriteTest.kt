/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.util.FileManager
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P0 against the REAL production logic behind [FileManager.moveFile]:
 * moving must never silently overwrite an existing destination file.
 * The public entry point derives its allowlisted roots from Android
 * Environment / /storage paths, unavailable on the JVM, so tests inject
 * the temp root through the internal overload; validation, collision
 * handling and the verified move itself are the production code.
 */
class MoveOverwriteTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun move(source: File, destDir: File): File? =
        FileManager.moveFile(source.absolutePath, destDir.absolutePath, listOf(tmp.root))

    private fun fileIn(dir: File, name: String, content: String): File =
        File(dir, name).apply { parentFile?.mkdirs(); writeText(content) }

    @Test
    fun `move su destinazione esistente non sovrascrive e segnala fallimento`() {
        val sourceDir = tmp.newFolder("Camera")
        val destDir = tmp.newFolder("Album")
        val source = fileIn(sourceDir, "foto.jpg", "nuova")
        val existing = fileIn(destDir, "foto.jpg", "originale da non perdere")

        val result = move(source, destDir)

        assertNull("collisione deve essere un fallimento esplicito", result)
        assertTrue("sorgente intatta", source.exists())
        assertEquals("nuova", source.readText())
        assertEquals("originale da non perdere", existing.readText())
    }

    @Test
    fun `due omonimi spostati nella stessa sessione non si distruggono`() {
        val destDir = tmp.newFolder("Album")
        val first = fileIn(tmp.newFolder("A"), "foto.jpg", "prima")
        val second = fileIn(tmp.newFolder("B"), "foto.jpg", "seconda")

        val firstResult = move(first, destDir)
        val secondResult = move(second, destDir)

        assertNotNull(firstResult)
        assertNull("il secondo omonimo non deve distruggere il primo", secondResult)
        assertEquals("prima", File(destDir, "foto.jpg").readText())
        assertTrue(second.exists())
        assertEquals("seconda", second.readText())
    }

    @Test
    fun `move senza collisione sposta davvero`() {
        val source = fileIn(tmp.newFolder("Camera"), "foto.jpg", "contenuto")
        val destDir = File(tmp.root, "AlbumNuovo")

        val result = move(source, destDir)

        assertNotNull(result)
        assertFalse(source.exists())
        assertEquals("contenuto", File(destDir, "foto.jpg").readText())
    }

    @Test
    fun `move di sorgente inesistente fallisce senza creare nulla`() {
        val destDir = tmp.newFolder("Album")

        val result = move(File(tmp.root, "non-esiste.jpg"), destDir)

        assertNull(result)
        assertTrue(destDir.listFiles().isNullOrEmpty())
    }
}
