/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.p0

import com.cleansweep.domain.media.MediaClassification
import com.cleansweep.domain.media.MediaClassification.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MediaStore maps .ts to video/mp2t, so TypeScript sources were
 * indexed as videos and entered month sessions (constants.ts, 145 B,
 * folder src, on device). The gate must keep source/code/text out of
 * every media list without excluding genuine media.
 */
class MediaClassificationTest {

    private fun classify(
        path: String,
        displayName: String? = path.substringAfterLast('/'),
        mimeType: String?,
        isVideo: Boolean,
        width: Int = 0,
        height: Int = 0,
        durationMs: Long = 0L
    ): Kind? = MediaClassification.classify(
        path, displayName, mimeType, isVideo, width, height, durationMs
    )

    @Test
    fun `TypeScript constants ts misclassified as MP2TS is excluded`() {
        assertNull(
            classify(
                path = "/storage/emulated/0/project/src/constants.ts",
                mimeType = "video/mp2t",
                isVideo = true
            )
        )
    }

    @Test
    fun `genuine transport stream with dimensions is included`() {
        assertEquals(
            Kind.VIDEO,
            classify(
                path = "/storage/emulated/0/Movies/recording.ts",
                mimeType = "video/mp2t",
                isVideo = true,
                width = 1920,
                height = 1080
            )
        )
        assertEquals(
            Kind.VIDEO,
            classify(
                path = "/storage/emulated/0/Movies/clip.mts",
                mimeType = "video/mp2t",
                isVideo = true,
                durationMs = 12_000L
            )
        )
    }

    @Test
    fun `ambiguous ts without evidence or with text mime is excluded`() {
        assertNull(
            classify("/x/a.ts", mimeType = "video/mp2t", isVideo = true, width = 1920)
        )
        assertNull(
            classify(
                "/x/a.ts", mimeType = "text/plain", isVideo = true,
                width = 1920, height = 1080
            )
        )
        assertNull(
            classify(
                "/x/a.ts", mimeType = "video/mp2t", isVideo = false,
                width = 1920, height = 1080
            )
        )
    }

    @Test
    fun `normal jpg and mp4 are included even with odd mime`() {
        assertEquals(
            Kind.IMAGE,
            classify("/x/photo.jpg", mimeType = "image/jpeg", isVideo = false)
        )
        assertEquals(
            Kind.VIDEO,
            classify("/x/movie.mp4", mimeType = "video/mp4", isVideo = true)
        )
        assertEquals(
            Kind.IMAGE,
            classify("/x/photo.JPG", mimeType = null, isVideo = true)
        )
        assertEquals(
            Kind.VIDEO,
            classify("/x/movie.MP4", mimeType = "application/octet-stream", isVideo = false)
        )
    }

    @Test
    fun `code and text extensions never pass whatever MediaStore claims`() {
        val names = listOf(
            "App.tsx", "types.cts", "index.mjs", "main.js", "Main.kt",
            "script.py", "notes.txt", "README.md", "data.json",
            "config.yaml", "page.html", "style.css", "archive.zip",
            "doc.pdf", "song.mp3"
        )
        for (name in names) {
            assertNull(
                name,
                classify(
                    "/x/$name", mimeType = "video/mp4", isVideo = true,
                    width = 1920, height = 1080, durationMs = 5_000L
                )
            )
            assertFalse(name, MediaClassification.isSupportedFileName(name))
        }
    }

    @Test
    fun `case insensitivity for ambiguous and supported names`() {
        assertNull(
            classify("/x/CONSTANTS.TS", mimeType = "VIDEO/MP2T", isVideo = true)
        )
        assertEquals(
            Kind.VIDEO,
            classify(
                "/x/REC.Ts", mimeType = "Video/MP2T; codecs=avc1",
                isVideo = true, width = 1280, height = 720
            )
        )
        assertTrue(MediaClassification.isSupportedFileName("Photo.JPEG"))
        assertTrue(MediaClassification.isVideoFileName("clip.MkV"))
        assertTrue(MediaClassification.isAmbiguousFileName("a.MTS"))
    }

    @Test
    fun `unknown extension needs specific media mime and mp2t needs evidence`() {
        assertEquals(
            Kind.IMAGE,
            classify("/x/photo.xyz", mimeType = "image/jpeg", isVideo = false)
        )
        assertEquals(
            Kind.VIDEO,
            classify("/x/movie.xyz", mimeType = "video/mp4", isVideo = true)
        )
        assertNull(
            classify("/x/movie.xyz", mimeType = "video/mp2t", isVideo = true)
        )
        assertEquals(
            Kind.VIDEO,
            classify(
                "/x/movie.xyz", mimeType = "video/mp2t", isVideo = true,
                width = 640, height = 480
            )
        )
        assertNull(classify("/x/file.xyz", mimeType = null, isVideo = true))
        assertNull(
            classify("/x/file.xyz", mimeType = "application/octet-stream", isVideo = true)
        )
        assertNull(
            classify("/x/file.xyz", mimeType = "text/plain", isVideo = false)
        )
        assertNull(classify("/x/noextension", mimeType = "image/*", isVideo = false))
    }

    @Test
    fun `display name and path are both checked restrictively`() {
        // Stale/ambiguous display name rejects a genuine-looking path.
        assertNull(
            classify(
                path = "/x/photo.jpg",
                displayName = "constants.ts",
                mimeType = "video/mp2t",
                isVideo = true
            )
        )
        // A media display name cannot launder a source/text path:
        // the path is the deletion target.
        assertNull(
            classify(
                path = "/x/src/constants.ts",
                displayName = "photo.jpg",
                mimeType = "image/jpeg",
                isVideo = false,
                width = 1920,
                height = 1080
            )
        )
        assertNull(
            classify(
                path = "/x/notes.txt",
                displayName = "photo.jpg",
                mimeType = "image/jpeg",
                isVideo = false
            )
        )
        assertEquals(
            Kind.IMAGE,
            classify(
                path = "/x/photo.jpg",
                displayName = null,
                mimeType = null,
                isVideo = false
            )
        )
        // Path kind wins over a disagreeing media display name.
        assertEquals(
            Kind.VIDEO,
            classify(
                path = "/x/movie.mp4",
                displayName = "photo.jpg",
                mimeType = "image/jpeg",
                isVideo = false
            )
        )
    }

    @Test
    fun `trailing dots and spaces do not hide the extension`() {
        assertNull(
            classify("/x/notes.txt ", mimeType = "image/jpeg", isVideo = false)
        )
        assertNull(
            classify("/x/constants.ts.", mimeType = "video/mp2t", isVideo = true)
        )
        assertEquals(
            Kind.IMAGE,
            classify("/x/photo.jpg ", mimeType = null, isVideo = false)
        )
        assertTrue(MediaClassification.isSupportedFileName("photo.jpg."))
    }

    @Test
    fun `ogg needs video evidence and common formats are supported`() {
        assertNull(
            classify("/x/song.ogg", mimeType = "audio/ogg", isVideo = false)
        )
        assertEquals(
            Kind.VIDEO,
            classify(
                "/x/movie.ogg", mimeType = "video/ogg", isVideo = true,
                width = 640, height = 480
            )
        )
        assertEquals(
            Kind.IMAGE,
            classify("/x/photo.jfif", mimeType = null, isVideo = false)
        )
        assertEquals(
            Kind.VIDEO,
            classify("/x/clip.3g2", mimeType = null, isVideo = true)
        )
        assertNull(
            classify(
                "/x/stream.asx", mimeType = "video/x-ms-asf",
                isVideo = true, width = 640, height = 480
            )
        )
    }

    @Test
    fun `empty or wildcard mime subtype never passes`() {
        assertNull(classify("/x/file.xyz", mimeType = "image/", isVideo = false))
        assertNull(classify("/x/file.xyz", mimeType = "video/", isVideo = true))
        assertNull(
            classify(
                "/x/rec.ts", mimeType = "video/*", isVideo = true,
                width = 640, height = 480
            )
        )
    }

    @Test
    fun `filesystem and known path gates are consistent`() {
        assertFalse(MediaClassification.isSupportedFileName("constants.ts"))
        assertFalse(MediaClassification.isSupportedFileName("clip.mts"))
        assertTrue(MediaClassification.isSupportedFileName("clip.m2ts"))
        assertFalse(
            MediaClassification.isPotentiallyMediaPath("/x/src/constants.ts")
        )
        assertFalse(
            MediaClassification.isPotentiallyMediaPath("/x/src/App.tsx")
        )
        assertTrue(
            MediaClassification.isPotentiallyMediaPath("/x/DCIM/photo.jpg")
        )
        assertTrue(
            MediaClassification.isPotentiallyMediaPath("/x/DCIM/noextension")
        )
    }
}
