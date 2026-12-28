/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.util.PathContainment
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P0: no destructive or move operation may act outside the chosen root,
 * through a symlink, into a sibling folder sharing a name prefix
 * (/DCIM-backup vs /DCIM), or via a user-supplied name containing ../.
 *
 * Seam: [PathContainment] (com.cleansweep.util), canonical and
 * segment-aware. Destructive paths additionally pass the disposition
 * gateway's own root/symlink validation; this helper is the pure,
 * JVM-testable containment contract.
 */
class PathContainmentTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fileIn(dir: File, name: String, content: String = "x"): File =
        File(dir, name).apply { parentFile?.mkdirs(); writeText(content) }

    @Test
    fun `symlink a cartella esterna resta fuori scope`() {
        val root = tmp.newFolder("DCIM")
        val outside = tmp.newFolder("esterna")
        val sentinel = fileIn(outside, "foto-importante.jpg", "non cancellare")
        val link = File(root, "collegamento")
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        } catch (e: Exception) {
            assumeNoException("symlink non supportati su questo filesystem", e)
        }

        assertFalse(PathContainment.isInside(root, File(link, "foto-importante.jpg")))
        assertTrue(sentinel.exists())
        assertEquals("non cancellare", sentinel.readText())
    }

    @Test
    fun `cartella sorella con prefisso comune resta fuori scope`() {
        val root = tmp.newFolder("DCIM")
        val sibling = tmp.newFolder("DCIM-backup")
        val other = fileIn(sibling, "foto.jpg")

        assertFalse(PathContainment.isInside(root, other))
    }

    @Test
    fun `nome con traversal viene rifiutato`() {
        val root = tmp.newFolder("DCIM")

        assertNull(PathContainment.resolveInside(root, "../segreto.txt"))
        assertNull(PathContainment.resolveInside(root, "sotto/../../segreto.txt"))
        assertNull(PathContainment.resolveInside(root, ""))
        assertNull(PathContainment.resolveInside(root, ".."))
    }

    @Test
    fun `nome valido risolve dentro la radice`() {
        val root = tmp.newFolder("DCIM")

        assertEquals(
            File(root, "album").canonicalFile,
            PathContainment.resolveInside(root, "album")
        )
        assertEquals(
            File(root, "album/foto.jpg").canonicalFile,
            PathContainment.resolveInside(root, "album/foto.jpg")
        )
    }

    @Test
    fun `radice stessa non e dentro se stessa`() {
        val root = tmp.newFolder("DCIM")
        val child = fileIn(root, "foto.jpg")

        assertFalse(PathContainment.isInside(root, root))
        assertTrue(PathContainment.isInside(root, child))
    }
}
