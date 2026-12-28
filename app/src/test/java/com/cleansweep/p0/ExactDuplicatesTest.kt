/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.domain.usecase.ContentHasher
import com.cleansweep.domain.usecase.ExactDuplicateClassifier
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P0: "exact" must mean same size AND same full-content hash.
 *
 * Seam: [ExactDuplicateClassifier] + [ContentHasher]
 * (com.cleansweep.domain.usecase). DuplicateFinderUseCase already
 * applies the same rule on the MediaItem path (sample pre-filter +
 * full-hash verification + pre-delete re-verification); these tests pin
 * the pure classifier so the rule cannot regress to partial hashes.
 */
class ExactDuplicatesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** Real full SHA-256 written in the test: expected values stay independent. */
    private val sha256 = object : ContentHasher {
        override fun fullHash(file: File): String =
            MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }
    }

    private fun write(name: String, bytes: ByteArray): File =
        File(tmp.root, name).apply { writeBytes(bytes) }

    @Test
    fun `video con stesso prefisso 256KiB e coda diversa non sono exact`() {
        val prefix = ByteArray(256 * 1024) { 7 }
        val a = write("a.mp4", prefix + byteArrayOf(1, 2, 3))
        val b = write("b.mp4", prefix + byteArrayOf(9, 9, 9)) // same size, same head

        val groups = ExactDuplicateClassifier.groupExact(listOf(a, b), sha256)

        assertTrue("prefisso uguale non basta per exact", groups.isEmpty())
    }

    @Test
    fun `immagini diverse con stessa thumbnail non sono exact`() {
        // Same simulated "thumbnail": identical leading bytes, different real
        // content, same size.
        val thumb = ByteArray(1024) { 3 }
        val a = write("a.jpg", thumb + ByteArray(4096) { 1 })
        val b = write("b.jpg", thumb + ByteArray(4096) { 2 })

        assertTrue(ExactDuplicateClassifier.groupExact(listOf(a, b), sha256).isEmpty())
    }

    @Test
    fun `video illeggibile o hash vuoto non crea gruppo exact`() {
        // Regression: a null stream used to become the valid-looking
        // signature "video-partial-" and unreadable videos grouped together.
        val a = write("a.mp4", ByteArray(10_000) { 1 })
        val b = write("b.mp4", ByteArray(10_000) { 2 })
        val failingHasher = object : ContentHasher {
            override fun fullHash(file: File): String = ""
        }

        assertTrue(ExactDuplicateClassifier.groupExact(listOf(a, b), failingHasher).isEmpty())
    }

    @Test
    fun `copie byte-identiche sono exact`() {
        val content = ByteArray(100_000) { (it % 251).toByte() }
        val a = write("a.mp4", content)
        val b = write("copia.mp4", content.copyOf())
        val c = write("altro.mp4", ByteArray(100_000) { 0 })

        val groups = ExactDuplicateClassifier.groupExact(listOf(a, b, c), sha256)

        assertEquals(1, groups.size)
        assertEquals(setOf(a, b), groups.single().files.toSet())
    }

    @Test
    fun `file cambiato dopo la scansione non e piu cancellabile come exact`() {
        val content = ByteArray(50_000) { 5 }
        val a = write("a.jpg", content)
        val b = write("b.jpg", content.copyOf())
        val group = ExactDuplicateClassifier.groupExact(listOf(a, b), sha256).single()

        // Same-size replacement after the scan (mtime+size cache fooled).
        b.writeBytes(ByteArray(50_000) { 6 })

        assertFalse(ExactDuplicateClassifier.stillExactCopy(b, group, sha256))
        assertTrue(ExactDuplicateClassifier.stillExactCopy(a, group, sha256))
    }

    @Test
    fun `file vuoti e size diverse mai exact`() {
        val empty1 = write("vuoto1.bin", ByteArray(0))
        val empty2 = write("vuoto2.bin", ByteArray(0))
        val small = write("piccolo.bin", byteArrayOf(1))
        val big = write("grande.bin", byteArrayOf(1, 1))

        assertTrue(
            ExactDuplicateClassifier.groupExact(listOf(empty1, empty2, small, big), sha256).isEmpty()
        )
    }
}
