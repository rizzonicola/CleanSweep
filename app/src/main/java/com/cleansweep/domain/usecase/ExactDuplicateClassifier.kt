/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.domain.usecase

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

/**
 * Hash completo del contenuto di un file. Implementazioni devono leggere
 * TUTTI i byte: un hash parziale (prefisso, thumbnail) non puo' mai
 * definire un duplicato "exact". Hash vuoto o eccezione = file non
 * classificabile, mai una signature valida.
 */
fun interface ContentHasher {
    fun fullHash(file: File): String
}

/** SHA-256 in streaming, senza caricare il file in memoria. */
object Sha256ContentHasher : ContentHasher {
    override fun fullHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Classificazione pura dei duplicati esatti: stessa dimensione (> 0) E
 * stesso hash completo. Fail-closed su hash vuoti, file illeggibili,
 * eccezioni dell'hasher e sostituzioni post-scansione.
 *
 * DuplicateFinderUseCase applica gia' la stessa regola sul percorso
 * MediaItem (sample pre-filtro + full-hash di verifica + riverifica
 * pre-delete); questo seam la rende testabile su JVM e riusabile.
 */
object ExactDuplicateClassifier {

    data class ExactGroup(
        val files: List<File>,
        val size: Long,
        val fullHash: String
    ) {
        init {
            require(files.size >= 2) { "Un gruppo exact richiede almeno due file" }
            require(size > 0) { "File vuoti non sono duplicati exact" }
            require(fullHash.isNotBlank()) { "Hash vuoto non definisce un gruppo exact" }
        }
    }

    fun groupExact(files: List<File>, hasher: ContentHasher): List<ExactGroup> =
        files
            .filter { it.isFile && it.length() > 0 }
            .groupBy { it.length() }
            .values
            .filter { it.size >= 2 }
            .flatMap { sameSize ->
                sameSize
                    .mapNotNull { file ->
                        val hash = hashOrNull(file, hasher) ?: return@mapNotNull null
                        file to hash
                    }
                    .groupBy({ it.second }, { it.first })
                    .filterValues { it.size >= 2 }
                    .map { (hash, groupFiles) ->
                        ExactGroup(
                            files = groupFiles,
                            size = groupFiles.first().length(),
                            fullHash = hash
                        )
                    }
            }

    /**
     * Riverifica fresca (nessuna cache) che [file] sia ancora una copia
     * esatta del gruppo: stessa dimensione e stesso hash completo.
     * Da chiamare immediatamente prima di qualsiasi cancellazione.
     */
    fun stillExactCopy(file: File, group: ExactGroup, hasher: ContentHasher): Boolean {
        if (!file.isFile || file.length() != group.size) return false
        val hash = hashOrNull(file, hasher) ?: return false
        return hash == group.fullHash
    }

    private fun hashOrNull(file: File, hasher: ContentHasher): String? =
        try {
            hasher.fullHash(file).takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
