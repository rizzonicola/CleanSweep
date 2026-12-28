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

package com.cleansweep.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.cleansweep.data.db.entity.PHashCache

@Dao
interface PHashDao {
    /**
     * Whole-cache load. Prefer [getHashesByPaths] with the paths actually
     * in scan scope: loading everything invites purge decisions about
     * files outside the current scope.
     */
    @Query("SELECT * FROM phash_cache")
    suspend fun getAllHashes(): List<PHashCache>

    @Query("SELECT * FROM phash_cache WHERE file_path IN (:paths)")
    suspend fun getHashesByPathsChunk(paths: List<String>): List<PHashCache>

    /** Scoped lookup, chunked under SQLite's bound-variable limit. */
    suspend fun getHashesByPaths(paths: Collection<String>): List<PHashCache> =
        paths.chunked(CHUNK_SIZE).flatMap { getHashesByPathsChunk(it) }

    @Upsert
    suspend fun upsertHashes(hashes: List<PHashCache>)

    @Query("DELETE FROM phash_cache WHERE file_path IN (:paths)")
    suspend fun deleteHashesByPathChunk(paths: List<String>)

    /** Chunked: a single IN (...) over a whole library can exceed SQLite limits. */
    suspend fun deleteHashesByPath(paths: Collection<String>) {
        paths.chunked(CHUNK_SIZE).forEach { deleteHashesByPathChunk(it) }
    }

}

private const val CHUNK_SIZE = 500
