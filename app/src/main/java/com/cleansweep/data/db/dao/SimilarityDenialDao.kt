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
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cleansweep.data.db.entity.SimilarityDenial

@Dao
interface SimilarityDenialDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDenials(denials: List<SimilarityDenial>)

    @Query("SELECT pairKey FROM similarity_denials")
    suspend fun getAllDenialKeys(): List<String>

    @Query(
        "DELETE FROM similarity_denials WHERE pathA IN (:paths) OR pathB IN (:paths)"
    )
    suspend fun deleteDenialsForPathsChunk(paths: List<String>)

    /**
     * Drops denials naming deleted/moved files. Chunked at 400 because
     * each path is bound twice. Denials are user decisions: only call
     * this for paths known to be gone, never as a blanket purge.
     */
    suspend fun deleteDenialsForPaths(paths: Collection<String>) {
        paths.chunked(400).forEach { deleteDenialsForPathsChunk(it) }
    }
}
