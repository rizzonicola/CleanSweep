/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Caches a verified exact-duplicate signature of a file to avoid
 * re-calculating it on subsequent scans.
 *
 * Only versioned full-content signatures are trusted
 * ("exact:v2:sha256:<hex>:<size>", written by DuplicateFinderUseCase).
 * Legacy weak signatures from partial/pixel hashing may still exist in old
 * databases; they are ignored, recomputed and deleted, never trusted.
 *
 * @param filePath The absolute path to the file, serving as its unique ID.
 * @param lastModified The last modification timestamp of the file when it was hashed.
 * @param size The size of the file in bytes when it was hashed.
 * @param signature The pre-calculated signature of the file.
 */
@Entity(
    tableName = "file_signature_cache",
    indices = [Index(value = ["size", "hash"], name = "index_file_signature_cache_size_hash")]
)
data class FileSignatureCache(
    @PrimaryKey val filePath: String,
    val lastModified: Long,
    val size: Long,
    val hash: String
)
