/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.util.ScreenshotDeletePolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P0: screenshot-and-delete must never delete the original video when the
 * conversion failed, and the generated JPEG must never overwrite an
 * existing same-name image.
 *
 * Seam: [ScreenshotDeletePolicy] (com.cleansweep.util), wired into
 * FileOperationsHelper.convertVideoToImage (unique output name) and
 * convertiECestinaOriginale (original trashed only after a verified
 * conversion; the opt-in itself is decided by the caller choosing
 * that entry point).
 */
class ScreenshotDeleteTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `conversione fallita non cancella mai il video originale`() {
        assertFalse(
            ScreenshotDeletePolicy.shouldDeleteOriginal(
                conversionSucceeded = false,
                screenshotDeletesVideo = true
            )
        )
        assertFalse(
            ScreenshotDeletePolicy.shouldDeleteOriginal(
                conversionSucceeded = false,
                screenshotDeletesVideo = false
            )
        )
    }

    @Test
    fun `originale cancellato solo dopo conversione riuscita e opt-in`() {
        assertTrue(
            ScreenshotDeletePolicy.shouldDeleteOriginal(
                conversionSucceeded = true,
                screenshotDeletesVideo = true
            )
        )
        assertFalse(
            ScreenshotDeletePolicy.shouldDeleteOriginal(
                conversionSucceeded = true,
                screenshotDeletesVideo = false
            )
        )
    }

    @Test
    fun `jpeg generato non sovrascrive omonimo esistente`() {
        val dir = tmp.newFolder("Camera")
        val video = File(dir, "clip.mp4").apply { writeText("video") }
        val existingJpeg = File(dir, "clip.jpg").apply { writeText("foto da non perdere") }

        val output = ScreenshotDeletePolicy.uniqueOutputFile(video)

        assertFalse("mai un file esistente", output.exists())
        assertEquals(dir.canonicalFile, output.parentFile?.canonicalFile)
        assertTrue(output.name.startsWith("clip"))
        assertTrue(output.name.endsWith(".jpg"))
        assertEquals("foto da non perdere", existingJpeg.readText())
    }

    @Test
    fun `senza collisione output e il nome naturale`() {
        val dir = tmp.newFolder("Camera")
        val video = File(dir, "clip.mp4").apply { writeText("video") }

        val output = ScreenshotDeletePolicy.uniqueOutputFile(video)

        assertEquals(File(dir, "clip.jpg").canonicalFile, output.canonicalFile)
    }

    @Test
    fun `collisioni multiple producono sempre nomi liberi`() {
        val dir = tmp.newFolder("Camera")
        val video = File(dir, "clip.mp4").apply { writeText("video") }
        File(dir, "clip.jpg").writeText("1")
        File(dir, "clip (1).jpg").writeText("2")

        val output = ScreenshotDeletePolicy.uniqueOutputFile(video)

        assertFalse(output.exists())
        assertEquals("1", File(dir, "clip.jpg").readText())
        assertEquals("2", File(dir, "clip (1).jpg").readText())
    }
}
