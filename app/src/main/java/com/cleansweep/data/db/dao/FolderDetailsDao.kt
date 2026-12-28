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
import androidx.room.Transaction
import androidx.room.Upsert
import com.cleansweep.data.db.entity.FolderDetailsCache
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDetailsDao {
    @Query("SELECT * FROM folder_details_cache")
    fun getAll(): Flow<List<FolderDetailsCache>>

    @Query("SELECT * FROM folder_details_cache WHERE path = :path LIMIT 1")
    suspend fun getFolderByPath(path: String): FolderDetailsCache?

    /** Existence check without materialising the whole cache. */
    @Query("SELECT EXISTS(SELECT 1 FROM folder_details_cache)")
    suspend fun hasAny(): Boolean

    /** Path-only projection for diff/purge computations. */
    @Query("SELECT path FROM folder_details_cache")
    suspend fun getAllPaths(): List<String>

    @Upsert
    suspend fun upsert(folder: FolderDetailsCache)

    @Upsert
    suspend fun upsertAll(folders: List<FolderDetailsCache>)

    @Query("DELETE FROM folder_details_cache WHERE path IN (:paths)")
    suspend fun deleteByPathChunk(paths: List<String>)

    /** Chunked under SQLite's bound-variable limit. */
    suspend fun deleteByPath(paths: Collection<String>) {
        paths.chunked(500).forEach { deleteByPathChunk(it) }
    }

    @Query("DELETE FROM folder_details_cache")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(folders: List<FolderDetailsCache>) {
        clear()
        upsertAll(folders)
    }
}
