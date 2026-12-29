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

import android.net.Uri
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.media.MediaClassification
import com.cleansweep.domain.model.DuplicateGroup
import com.cleansweep.domain.model.SimilarGroup

@Entity(
    tableName = "media_item_refs",
    foreignKeys = [
        ForeignKey(
            entity = ScanResultGroupCacheEntry::class,
            parentColumns = ["uniqueId"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        // Unique: a group can never hold the same item twice; the
        // groupId prefix also serves the per-group lookup.
        Index(value = ["groupId", "mediaItemId"], unique = true, name = "index_media_item_refs_groupId_mediaItemId"),
        Index(value = ["mediaItemId"], name = "index_media_item_refs_mediaItemId")
    ]
)
data class MediaItemRefCacheEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val groupId: String,
    val mediaItemId: String,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val dateAdded: Long,
    val dateModified: Long,
    val size: Long,
    val bucketId: String,
    val bucketName: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int
)

fun MediaItem.toCacheEntry(groupId: String): MediaItemRefCacheEntry {
    return MediaItemRefCacheEntry(
        groupId = groupId,
        mediaItemId = this.id,
        uri = this.uri,
        displayName = this.displayName,
        mimeType = this.mimeType,
        dateAdded = this.dateAdded,
        dateModified = this.dateModified,
        size = this.size,
        bucketId = this.bucketId,
        bucketName = this.bucketName,
        isVideo = this.isVideo,
        width = this.width,
        height = this.height
    )
}

fun MediaItemRefCacheEntry.toMediaItem(
    isVideoOverride: Boolean = this.isVideo
): MediaItem {
    return MediaItem(
        id = this.mediaItemId,
        uri = this.uri,
        displayName = this.displayName,
        mimeType = this.mimeType,
        dateAdded = this.dateAdded,
        dateModified = this.dateModified,
        size = this.size,
        bucketId = this.bucketId,
        bucketName = this.bucketName,
        isVideo = isVideoOverride,
        width = this.width,
        height = this.height
    )
}

/**
 * Cached refs re-enter through here on duplicate-cache loads, so the
 * same classification gate applies: a row cached before the gate
 * existed (e.g. TypeScript indexed as video/mp2t) must not resurface
 * as a deletable duplicate. Kind is corrected from the gate.
 */
private fun List<MediaItemRefCacheEntry>.toClassifiedMediaItems(): List<MediaItem> =
    mapNotNull { entry ->
        val kind = MediaClassification.classify(
            path = entry.mediaItemId,
            displayName = entry.displayName,
            mimeType = entry.mimeType,
            mediaStoreIsVideo = entry.isVideo,
            width = entry.width,
            height = entry.height
        ) ?: return@mapNotNull null
        entry.toMediaItem(
            isVideoOverride = kind == MediaClassification.Kind.VIDEO
        )
    }

fun List<MediaItemRefCacheEntry>.toDuplicateGroup(
    groupCacheEntry: ScanResultGroupCacheEntry
): DuplicateGroup? {
    // Legacy/corrupt rows may lack the signature; drop the group
    // instead of crashing every cache load on `!!`.
    val signature = groupCacheEntry.signature ?: return null
    val items = toClassifiedMediaItems()
    return DuplicateGroup(
        signature = signature,
        items = items,
        sizePerFile = items.firstOrNull()?.size ?: 0L
    )
}

fun List<MediaItemRefCacheEntry>.toSimilarGroup(
    groupCacheEntry: ScanResultGroupCacheEntry
): SimilarGroup? {
    val pHash = groupCacheEntry.pHash ?: return null
    return SimilarGroup(
        pHash = pHash,
        items = toClassifiedMediaItems()
    )
}
