/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.util

import java.io.File
import java.nio.file.Files

/**
 * Policy pura screenshot-e-cancella: l'originale puo' sparire solo dopo
 * una conversione riuscita e verificata, e solo se l'utente ha attivato
 * l'opzione. Il JPEG generato non sovrascrive mai un omonimo esistente.
 *
 * Collegata a FileOperationsHelper.convertVideoToImage (nome output) e
 * convertiECestinaOriginale (gate sul cestino dell'originale).
 */
object ScreenshotDeletePolicy {

    fun shouldDeleteOriginal(
        conversionSucceeded: Boolean,
        screenshotDeletesVideo: Boolean
    ): Boolean = conversionSucceeded && screenshotDeletesVideo

    /**
     * File JPEG libero accanto al video: "nome.jpg", poi "nome (1).jpg",
     * "nome (2).jpg", ... Mai un file esistente ne' un symlink pendente.
     * La creazione effettiva resta create-new nel chiamante, cosi' una
     * comparsa concorrente dello stesso nome fallisce invece di troncare.
     */
    fun uniqueOutputFile(videoFile: File): File {
        val parent = videoFile.absoluteFile.parentFile ?: File(".").absoluteFile
        val base = videoFile.nameWithoutExtension.ifBlank { "screenshot" }
        var candidate = File(parent, "$base.jpg")
        var index = 1
        while (candidate.exists() || Files.isSymbolicLink(candidate.toPath())) {
            candidate = File(parent, "$base ($index).jpg")
            index++
        }
        return candidate
    }
}
