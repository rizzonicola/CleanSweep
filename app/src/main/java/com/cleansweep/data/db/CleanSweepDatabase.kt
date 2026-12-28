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

package com.cleansweep.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cleansweep.data.db.converter.Converters
import com.cleansweep.data.db.dao.FileSignatureDao
import com.cleansweep.data.db.dao.FolderDetailsDao
import com.cleansweep.data.db.dao.PHashDao
import com.cleansweep.data.db.dao.ScanResultCacheDao
import com.cleansweep.data.db.dao.SimilarityDenialDao
import com.cleansweep.data.db.dao.UnreadableFileCacheDao
import com.cleansweep.data.db.entity.FileSignatureCache
import com.cleansweep.data.db.entity.FolderDetailsCache
import com.cleansweep.data.db.entity.MediaItemRefCacheEntry
import com.cleansweep.data.db.entity.PHashCache
import com.cleansweep.data.db.entity.ScanResultGroupCacheEntry
import com.cleansweep.data.db.entity.SimilarityDenial
import com.cleansweep.data.db.entity.UnreadableFileCache

@Database(
    entities = [
        FileSignatureCache::class,
        FolderDetailsCache::class,
        PHashCache::class,
        ScanResultGroupCacheEntry::class,
        MediaItemRefCacheEntry::class,
        UnreadableFileCache::class,
        SimilarityDenial::class
    ],
    version = 4,
    autoMigrations = [],
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class CleanSweepDatabase : RoomDatabase() {
    abstract fun fileSignatureDao(): FileSignatureDao
    abstract fun folderDetailsDao(): FolderDetailsDao
    abstract fun pHashDao(): PHashDao
    abstract fun scanResultCacheDao(): ScanResultCacheDao
    abstract fun unreadableFileCacheDao(): UnreadableFileCacheDao
    abstract fun similarityDenialDao(): SimilarityDenialDao

    companion object {
        const val DATABASE_NAME = "cleansweep_db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE scan_result_groups ADD COLUMN scopeType TEXT NOT NULL DEFAULT 'FULL'")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS similarity_denials (
                        pairKey TEXT NOT NULL,
                        pathA TEXT NOT NULL,
                        pathB TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        PRIMARY KEY(pairKey)
                    )
                """.trimIndent())
                // The v1/v2 schema named this table similar_group_cache
                // (see schemas 1.json/2.json); dropping "similar_groups"
                // was a no-op that left the orphan table behind.
                db.execSQL("DROP TABLE IF EXISTS similar_group_cache")
            }
        }

        /**
         * v4: cache-query indices only, plus cleanup of artefacts the
         * broken 2->3 migration left behind. No user data lives in this
         * database (hash/folder/scan caches + similarity denials, which
         * are untouched), so every statement here is safe to re-run.
         *
         * NOTE for integration: DatabaseModule must register this
         * migration, otherwise Room refuses to open a v3 database.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Orphan table from the wrong-name drop in MIGRATION_2_3
                // for databases that already upgraded to v3.
                db.execSQL("DROP TABLE IF EXISTS similar_group_cache")
                db.execSQL("DROP TABLE IF EXISTS similar_groups")

                // v1-v3 declared index_media_item_refs_groupId on
                // media_item_refs; the v4 entity no longer does. Room
                // validates the post-migration schema exactly, so leaving
                // the old index behind crashes every upgrade with an
                // existing database ("Migration didn't properly handle").
                db.execSQL("DROP INDEX IF EXISTS index_media_item_refs_groupId")

                // Legacy summary rows may carry the other spelling.
                db.execSQL(
                    "UPDATE scan_result_groups SET groupType = 'SUMMARY_UNSCANNABLE' " +
                        "WHERE groupType = 'UNSCANNABLE_SUMMARY'"
                )

                // Refs whose group is gone, then duplicate refs for the
                // same group+item (re-saves inserted fresh auto-id rows),
                // so the unique index below can be created.
                db.execSQL(
                    "DELETE FROM media_item_refs WHERE groupId NOT IN " +
                        "(SELECT uniqueId FROM scan_result_groups)"
                )
                db.execSQL(
                    "DELETE FROM media_item_refs WHERE id NOT IN " +
                        "(SELECT MIN(id) FROM media_item_refs GROUP BY groupId, mediaItemId)"
                )

                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_file_signature_cache_size_hash " +
                        "ON file_signature_cache (size, hash)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_phash_cache_size_p_hash " +
                        "ON phash_cache (size, p_hash)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_folder_details_cache_name " +
                        "ON folder_details_cache (name)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_scan_result_groups_scopeType_groupType_timestamp " +
                        "ON scan_result_groups (scopeType, groupType, timestamp)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_media_item_refs_groupId_mediaItemId " +
                        "ON media_item_refs (groupId, mediaItemId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_media_item_refs_mediaItemId " +
                        "ON media_item_refs (mediaItemId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_unreadable_file_cache_lastModified " +
                        "ON unreadable_file_cache (lastModified)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_similarity_denials_pathA " +
                        "ON similarity_denials (pathA)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_similarity_denials_pathB " +
                        "ON similarity_denials (pathB)"
                )
            }
        }
    }
}
