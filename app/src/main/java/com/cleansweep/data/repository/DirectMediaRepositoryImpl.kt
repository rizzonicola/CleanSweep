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

package com.cleansweep.data.repository

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import com.cleansweep.R
import com.cleansweep.data.db.dao.FolderDetailsDao
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.OperazioniSicure
import com.cleansweep.data.disposizione.Origine
import com.cleansweep.data.db.entity.FolderDetailsCache
import com.cleansweep.data.model.MediaItem
import com.cleansweep.di.AppModule
import com.cleansweep.domain.bus.AppLifecycleEventBus
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.media.MediaClassification
import com.cleansweep.domain.model.FolderDetails
import com.cleansweep.domain.model.IndexingStatus
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.util.FileManager
import com.cleansweep.util.FileOperationsHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Singleton
class DirectMediaRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val folderDetailsDao: FolderDetailsDao,
    private val preferencesRepository: PreferencesRepository,
    @AppModule.ApplicationScope private val externalScope: CoroutineScope,
    private val fileOperationsHelper: FileOperationsHelper,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    private val appLifecycleEventBus: AppLifecycleEventBus
) : MediaRepository {

    private val logTag ="DirectMediaRepo"
    private val dimensionlogTag ="ImageDimensionDebug"

    private var folderDetailsCache: List<FolderDetails>? = null
    private var lastFileDiscoveryCache: List<File>? = null

    @Volatile
    private var lastKnownFolderState: Set<String>? = null

    private val _isPerformingBackgroundRefresh = MutableStateFlow(false)
    override val isPerformingBackgroundRefresh: StateFlow<Boolean> = _isPerformingBackgroundRefresh.asStateFlow()
    private val isBackgroundRefreshRunning = AtomicBoolean(false)
    // Last completed on-resume folder check: the check walks the whole
    // external storage twice, so rapid foreground/background cycles must
    // not repeat it (month-first home does not need folder data at all).
    // External changes are still picked up within the throttle window,
    // on folder events, pull-to-refresh and process restart.
    private val lastFolderCheckAtMillis = AtomicLong(0L)

    // Translated folder name used for exclusion filters
    private val localizedToEditFolderName: String by lazy { context.getString(R.string.folder_name_to_edit) }

    // Hoisted (R8): was re-created for every MediaItem built from a
    // MediaStore row (30k Uri allocations on a large library load).
    private val externalFilesUri = MediaStore.Files.getContentUri("external")

    private val mediaStoreProjection = arrayOf(
        MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATA,
        MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE,
        MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns.DATE_MODIFIED,
        MediaStore.Files.FileColumns.DATE_TAKEN,
        MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.BUCKET_ID,
        MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME, MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.Files.FileColumns.WIDTH, MediaStore.Files.FileColumns.HEIGHT,
        MediaStore.MediaColumns.ORIENTATION, MediaStore.MediaColumns.DURATION
    )


    init {
        // Listen for folder updates and apply them directly to the DB cache.
        listenForFolderUpdates()
        // Listen for app lifecycle events to invalidate session caches
        listenForAppLifecycle()
    }

    private fun listenForAppLifecycle() {
        externalScope.launch {
            appLifecycleEventBus.appResumeEvent.collect {
                // On-resume logic is now handled by MainViewModel calling checkForChangesAndInvalidate()
            }
        }
    }

    private fun listenForFolderUpdates() {
        externalScope.launch(Dispatchers.IO) {
            folderUpdateEventBus.events.collect { event ->
                Log.d(logTag, "Repository received folder update event: [redacted]")
                when (event) {
                    is FolderUpdateEvent.FolderBatchUpdate -> {
                        val pathsToDelete = mutableListOf<String>()
                        val updatesToUpsert = mutableListOf<FolderDetailsCache>()

                        event.updates.forEach { (path, delta) ->
                            val folder = folderDetailsDao.getFolderByPath(path)
                            if (folder != null) {
                                val newItemCount = folder.itemCount + delta.itemCountChange
                                if (newItemCount <= 0) {
                                    pathsToDelete.add(path)
                                } else {
                                    updatesToUpsert.add(folder.copy(
                                        itemCount = newItemCount,
                                        totalSize = (folder.totalSize + delta.sizeChange).coerceAtLeast(0)
                                    ))
                                }
                            }
                        }

                        if (pathsToDelete.isNotEmpty()) {
                            folderDetailsDao.deleteByPath(pathsToDelete)
                        }
                        if (updatesToUpsert.isNotEmpty()) {
                            folderDetailsDao.upsertAll(updatesToUpsert)
                        }
                    }
                    is FolderUpdateEvent.FolderAdded -> {
                        if (folderDetailsDao.getFolderByPath(event.path) == null) {
                            val newCacheEntry = FolderDetailsCache(
                                path = event.path,
                                name = event.name,
                                itemCount = 0,
                                totalSize = 0,
                                isSystemFolder = false // Default
                            )
                            folderDetailsDao.upsert(newCacheEntry)
                        }
                    }
                    is FolderUpdateEvent.FullRefreshRequired -> {
                        // The event signals that a significant change happened elsewhere.
                        // We invalidate our caches. The next observer of our flows
                        // will automatically trigger a full rescan.
                        invalidateFolderCache()
                    }
                }
            }
        }
    }

    // Helper class to cache MediaStore query results
    private data class MediaStoreCache(
        val id: Long,
        val displayName: String?,
        val mimeType: String?,
        val dateAdded: Long,
        val dateModified: Long,
        val dateTaken: Long,
        val size: Long,
        val bucketId: String?,
        val bucketName: String?,
        val isVideo: Boolean,
        val width: Int,
        val height: Int,
        val orientation: Int
    )

    /**
     * Reusable cursor row (R8): streaming consumers build their
     * MediaItem straight from this holder instead of retaining a
     * whole-library map of [MediaStoreCache] until the load ends.
     * Consumers must copy anything they keep: fields are overwritten
     * by the next row.
     */
    private class MediaStoreRow {
        var id: Long = 0
        var displayName: String? = null
        var mimeType: String? = null
        var dateAdded: Long = 0
        var dateModified: Long = 0
        var dateTaken: Long = 0
        var size: Long = 0
        var bucketId: String? = null
        var bucketName: String? = null
        var isVideo: Boolean = false
        var width: Int = 0
        var height: Int = 0
        var orientation: Int = 0
        var durationMs: Long = 0

        fun toCache() = MediaStoreCache(
            id, displayName, mimeType, dateAdded, dateModified, dateTaken, size,
            bucketId, bucketName, isVideo, width, height, orientation
        )
    }

    override suspend fun checkForChangesAndInvalidate(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastFolderCheckAtMillis.get() < FOLDER_CHECK_THROTTLE_MS) {
            return@withContext false
        }
        if (isBackgroundRefreshRunning.compareAndSet(false, true)) {
            Log.d("CacheDebug", "Starting background folder refresh check.")
            var changesFound = false
            try {
                // This check is now only for existing caches. The initial scan is triggered by the observer.
                val hasCache = folderDetailsDao.hasAny()
                if (!hasCache) {
                    Log.d("CacheDebug", "Cache is empty, skipping on-resume check. Observer will trigger initial scan.")
                    return@withContext false
                }

                _isPerformingBackgroundRefresh.value = true

                // --- SCAN ---
                val (mediaFolderDetails, _) = performSinglePassFileSystemScan()
                val targetFolders = findViableTargetFolders()
                val newMediaFolderCacheEntries = mediaFolderDetails.map { it.toFolderDetailsCache() }
                val newTargetFolderCacheEntries = targetFolders.map { (path, name) ->
                    FolderDetailsCache(path = path, name = name, itemCount = 0, totalSize = 0, isSystemFolder = false)
                }
                val allNewFolderCacheEntries = (newMediaFolderCacheEntries + newTargetFolderCacheEntries)
                    .distinctBy { it.path }

                // --- COMPARE ---
                val currentCache = folderDetailsDao.getAll().first().toSet()
                val newCache = allNewFolderCacheEntries.toSet()

                if (currentCache != newCache) {
                    Log.d("CacheDebug", "Change detected. Old count: ${currentCache.size}, New count: ${newCache.size}. Updating cache.")
                    changesFound = true
                    // --- ATOMIC SWAP ---
                    folderDetailsDao.replaceAll(allNewFolderCacheEntries)
                    Log.d("CacheDebug", "Cache atomically updated via DAO transaction.")
                } else {
                    Log.d("CacheDebug", "No external changes detected. Cache is up-to-date.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CacheDebug", "Error during background folder refresh (${e.javaClass.simpleName})")
                changesFound = false // Don't signal a change if an error occurred
            } finally {
                lastFolderCheckAtMillis.set(System.currentTimeMillis())
                _isPerformingBackgroundRefresh.value = false
                isBackgroundRefreshRunning.set(false)
                Log.d("CacheDebug", "Background folder refresh check finished.")
            }
            return@withContext changesFound
        } else {
            Log.d("CacheDebug", "Skipping background refresh: already in progress.")
            return@withContext false
        }
    }

    private fun invalidateCaches() {
        folderDetailsCache = null
        lastFileDiscoveryCache = null // Invalidate file discovery cache
        externalScope.launch {
            folderDetailsDao.clear()
        }
    }

    override fun invalidateFolderCache() {
        Log.d("CacheDebug", "Forced invalidation. Clearing all folder caches (Memory, DB, and state).")
        lastKnownFolderState = null
        invalidateCaches()
    }

    override suspend fun getCachedFolderSnapshot(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        return@withContext folderDetailsDao.getAll().first().map { it.path to it.name }
    }

    override suspend fun cleanupGhostFolders() { /* No-op */ }

    override fun getMediaFromBuckets(bucketIds: List<String>): Flow<List<MediaItem>> = flow {
        if (bucketIds.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        Log.d(logTag, "Starting batched media fetch for buckets: [redacted]")

        // Step 1: Pre-fetch all available MediaStore data for the target buckets into a map for fast lookups.
        val mediaStoreDataMap = getMediaStoreDataForBuckets(bucketIds)
        Log.d(logTag, "Pre-fetched ${mediaStoreDataMap.size} items from MediaStore.")

        // Step 2: Get a lightweight list of all File objects from the file system, NON-RECURSIVELY.
        val fileSystemFiles = withContext(Dispatchers.IO) {
            bucketIds.flatMap { bucketPath ->
                try {
                    File(bucketPath)
                        .listFiles { file -> file.isFile && isMediaFile(file) }
                        ?.toList() ?: emptyList()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(logTag, "Error reading files from bucket: [redacted] (${e.javaClass.simpleName})")
                    emptyList<File>()
                }
            }.toSet()
        }
        Log.d(logTag, "Direct non-recursive file scan found ${fileSystemFiles.size} total files.")


        // Step 3: Combine and sort the list of File objects to establish the processing order.
        // lastModified is read ONCE per file into a pair and the pairs
        // are sorted (R4): sortedByDescending { it.lastModified() }
        // re-stat'ed both operands on every comparison (~32k stats
        // for a 1.5k folder). exists() is only paid for MediaStore-only
        // paths (a stale row for an externally deleted file); paths
        // just returned by listFiles were seen a moment ago. A
        // MediaStore-only path with lastModified 0 is re-checked with
        // exists() so a genuine epoch timestamp is not dropped.
        val sortedFileIndex = withContext(Dispatchers.Default) {
            val fileSystemPaths = fileSystemFiles.mapTo(LinkedHashSet()) { it.absolutePath }
            (fileSystemPaths + mediaStoreDataMap.keys)
                .mapNotNull { path ->
                    val file = File(path)
                    val lastModified = file.lastModified()
                    if (path !in fileSystemPaths && lastModified == 0L && !file.exists()) {
                        null
                    } else {
                        file to lastModified
                    }
                }
                .sortedByDescending { it.second }
                .map { it.first }
        }
        Log.d(logTag, "Discovered and sorted ${sortedFileIndex.size} unique files.")

        // Step 4: Process the sorted list, stream results, and track un-indexed files.
        // First batch stays tiny so the first card renders fast; later
        // batches are larger (R4): 20-item batches meant ~78 state
        // emissions with cumulative list copies for a 1.5k folder.
        val initialBatchSize = 5
        val subsequentBatchSize = 50
        val batch = mutableListOf<MediaItem>()
        val unindexedPathsToScan = mutableListOf<String>()
        var isFirstBatch = true

        for (file in sortedFileIndex) {
            currentCoroutineContext().ensureActive()

            val mediaItem = mediaStoreDataMap[file.absolutePath]?.let { cache ->
                createMediaItemFromMediaStore(file, cache)
            } ?: run {
                unindexedPathsToScan.add(file.absolutePath) // This file was missed by MediaStore, queue it for indexing.
                createMediaItemFromFile(file)
            }

            mediaItem?.let { batch.add(it) }

            val currentBatchSize = if (isFirstBatch) initialBatchSize else subsequentBatchSize
            if (batch.size >= currentBatchSize) {
                emit(batch.toList())
                batch.clear()
                if (isFirstBatch) isFirstBatch = false
            }
        }

        if (batch.isNotEmpty()) {
            emit(batch)
        }
        Log.d(logTag, "Finished streaming all items.")

        // Step 5: Proactively index any files that were missed by MediaStore for the next session.
        if (unindexedPathsToScan.isNotEmpty()) {
            Log.d(logTag, "Found ${unindexedPathsToScan.size} un-indexed files. Triggering background scan.")
            externalScope.launch {
                scanFolders(unindexedPathsToScan)
            }
        }
    }.flowOn(Dispatchers.Default)


    override suspend fun getAllMediaItems(): List<MediaItem> = withContext(Dispatchers.IO) {
        // Month home load: MediaStore only, NO File.exists() per item on
        // this critical path (was one stat per library item before the
        // first month could render). Trade-off: a stale MediaStore row
        // for an externally deleted file can appear until the next
        // MediaStore scan; it is never applied blindly (apply
        // re-validates existence) and folder flow is untouched.
        // No global sort here (N7): the only caller groups by month, and
        // MonthSessions.group sorts each month chronologically itself.
        // Streamed straight from the cursor into the result list (R8):
        // no intermediate whole-library map of MediaStoreCache retained
        // until the end of the load. Duplicate DATA rows (not expected:
        // DATA is an absolute path) keep the first row.
        val items = mutableListOf<MediaItem>()
        val seenPaths = HashSet<String>()
        queryMediaStoreRows(
            selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
            selectionArgs = arrayOf(
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
            )
        ) { path, row ->
            if (seenPaths.add(path)) {
                items += mediaItemFromRow(path, row)
            }
        }
        items
    }

    /**
     * MediaStore rows for the given bucket folders, keyed by path.
     * Folder sessions only: the map is the lookup that lets the
     * filesystem walk merge indexed and unindexed files.
     */
    private suspend fun getMediaStoreDataForBuckets(bucketPaths: List<String>): Map<String, MediaStoreCache> =
        withContext(Dispatchers.IO) {
            // CORRECT WAY: Use BUCKET_ID for non-recursive folder selection.
            // BUCKET_ID is a hash of the lowercase folder path.
            val calculatedBucketIds = bucketPaths.map { it.lowercase(Locale.ROOT).hashCode().toString() }
            if (calculatedBucketIds.isEmpty()) {
                return@withContext emptyMap()
            }

            // Create a WHERE clause with placeholders: "BUCKET_ID IN (?,?,?)"
            val placeholders = calculatedBucketIds.joinToString(separator = ",") { "?" }
            val cacheMap = mutableMapOf<String, MediaStoreCache>()
            queryMediaStoreRows(
                selection = "${MediaStore.Files.FileColumns.BUCKET_ID} IN ($placeholders)" +
                    " AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
                selectionArgs = (calculatedBucketIds +
                    arrayOf(
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
                    )).toTypedArray()
            ) { path, row ->
                cacheMap[path] = row.toCache()
            }
            cacheMap
        }

    /**
     * MediaStore rows for exactly [paths] (C2): a targeted
     * `DATA IN (...)` query per chunk instead of scanning the whole
     * library to resolve a handful of paths (the thumbnail prewarm
     * called this per folder batch: ~78 full-library queries for one
     * large folder). Chunked well under SQLite's bound-variable limit
     * on old Android versions. Same media-type filter as the full
     * scan it replaces, so non-media paths still miss and fall back
     * to filesystem creation in the caller.
     */
    private suspend fun getMediaStoreDataForPaths(paths: Collection<String>): Map<String, MediaStoreCache> =
        withContext(Dispatchers.IO) {
            val cacheMap = mutableMapOf<String, MediaStoreCache>()
            for (chunk in paths.chunked(MEDIASTORE_PATH_CHUNK)) {
                val placeholders = chunk.joinToString(separator = ",") { "?" }
                queryMediaStoreRows(
                    selection = "${MediaStore.Files.FileColumns.DATA} IN ($placeholders)" +
                        " AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
                    selectionArgs = (chunk +
                        arrayOf(
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
                        )).toTypedArray()
                ) { path, row ->
                    cacheMap[path] = row.toCache()
                }
            }
            cacheMap
        }

    /**
     * Runs one MediaStore query, handing each row to [onRow] as
     * (path, reusable row holder). Bucket id/name and mime type are
     * interned through a per-query map (R8): the cursor otherwise
     * allocates a fresh copy of the same few strings for every one of
     * tens of thousands of rows, all retained in the resulting items.
     * Query failures keep the previous behaviour: log and return what
     * was read so far (empty on an early failure).
     */
    private fun queryMediaStoreRows(
        selection: String,
        selectionArgs: Array<String>,
        onRow: (String, MediaStoreRow) -> Unit
    ) {
        val interned = HashMap<String, String>()
        fun intern(value: String?): String? =
            value?.let { interned.getOrPut(it) { it } }
        try {
            context.contentResolver.query(
                externalFilesUri, mediaStoreProjection, selection, selectionArgs, null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
                val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                // DATE_TAKEN is milliseconds (unlike ADDED/MODIFIED).
                // Tolerate providers without the column: capture date
                // is an enhancement, never a reason to lose the row.
                val dateTakenColumn = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_TAKEN)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val bucketIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.BUCKET_ID)
                val bucketNameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
                val mediaTypeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val widthColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.WIDTH)
                val heightColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.HEIGHT)
                val orientationColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.ORIENTATION)
                // Duration is classification evidence for ambiguous
                // .ts/.mts/.ogg; tolerate providers without it.
                val durationColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)

                val row = MediaStoreRow()
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataColumn)
                    if (!path.isNullOrBlank()) {
                        row.id = cursor.getLong(idColumn)
                        row.displayName = cursor.getString(nameColumn)
                        row.mimeType = intern(cursor.getString(mimeColumn))
                        row.dateAdded = cursor.getLong(dateAddedColumn)
                        row.dateModified = cursor.getLong(dateModifiedColumn)
                        row.dateTaken = if (dateTakenColumn >= 0 && !cursor.isNull(dateTakenColumn)) {
                            cursor.getLong(dateTakenColumn)
                        } else 0L
                        row.size = cursor.getLong(sizeColumn)
                        row.bucketId = intern(cursor.getString(bucketIdColumn))
                        row.bucketName = intern(cursor.getString(bucketNameColumn))
                        row.isVideo = cursor.getInt(mediaTypeColumn) ==
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                        row.width = cursor.getInt(widthColumn)
                        row.height = cursor.getInt(heightColumn)
                        row.orientation = cursor.getInt(orientationColumn)
                        row.durationMs = if (durationColumn >= 0 &&
                            !cursor.isNull(durationColumn)
                        ) {
                            cursor.getLong(durationColumn)
                        } else 0L
                        // MEDIA_TYPE alone is not proof of media:
                        // MediaStore maps .ts to video/mp2t, so
                        // TypeScript sources arrive as "videos".
                        // Gate every query (month, bucket, by-path)
                        // here so a rejected row cannot re-enter
                        // through another entry point.
                        val kind = MediaClassification.classify(
                            path = path,
                            displayName = row.displayName,
                            mimeType = row.mimeType,
                            mediaStoreIsVideo = row.isVideo,
                            width = row.width,
                            height = row.height,
                            durationMs = row.durationMs
                        )
                        if (kind != null) {
                            row.isVideo = kind == MediaClassification.Kind.VIDEO
                            onRow(path, row)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Failed to query MediaStore data (${e.javaClass.simpleName})")
        }
    }

    private fun createMediaItemFromMediaStore(file: File, cache: MediaStoreCache): MediaItem =
        mediaItemFromMediaStore(
            path = file.absolutePath,
            id = cache.id,
            displayName = cache.displayName,
            mimeType = cache.mimeType,
            dateAdded = cache.dateAdded,
            dateModified = cache.dateModified,
            dateTaken = cache.dateTaken,
            size = cache.size,
            bucketId = cache.bucketId,
            bucketName = cache.bucketName,
            isVideo = cache.isVideo,
            width = cache.width,
            height = cache.height,
            orientation = cache.orientation
        )

    private fun mediaItemFromRow(path: String, row: MediaStoreRow): MediaItem =
        mediaItemFromMediaStore(
            path = path,
            id = row.id,
            displayName = row.displayName,
            mimeType = row.mimeType,
            dateAdded = row.dateAdded,
            dateModified = row.dateModified,
            dateTaken = row.dateTaken,
            size = row.size,
            bucketId = row.bucketId,
            bucketName = row.bucketName,
            isVideo = row.isVideo,
            width = row.width,
            height = row.height,
            orientation = row.orientation
        )

    private fun secondsToMillisSaturating(seconds: Long): Long = when {
        seconds <= 0L -> seconds
        seconds > Long.MAX_VALUE / 1000L -> Long.MAX_VALUE
        else -> seconds * 1000L
    }

    private fun mediaItemFromMediaStore(
        path: String,
        id: Long,
        displayName: String?,
        mimeType: String?,
        dateAdded: Long,
        dateModified: Long,
        dateTaken: Long,
        size: Long,
        bucketId: String?,
        bucketName: String?,
        isVideo: Boolean,
        width: Int,
        height: Int,
        orientation: Int
    ): MediaItem {
        val needsSwap = orientation == 90 || orientation == 270
        // String-derived fallbacks matching File(path).name/.parent for
        // the absolute paths MediaStore stores, without allocating a
        // File per item on the library load (R8).
        val slash = path.lastIndexOf('/')
        val parentPath = when {
            slash > 0 -> path.substring(0, slash)
            slash == 0 -> "/"
            else -> null
        }
        return MediaItem(
            id = path,
            uri = ContentUris.withAppendedId(externalFilesUri, id),
            displayName = displayName ?: path.substring(slash + 1),
            mimeType = mimeType ?: "application/octet-stream",
            // DATE_ADDED/MODIFIED are seconds; DATE_TAKEN is already
            // milliseconds. Saturate instead of overflowing on absurd
            // provider values: MonthSessions rejects far-future dates.
            dateAdded = secondsToMillisSaturating(dateAdded),
            dateModified = secondsToMillisSaturating(dateModified),
            dateTaken = dateTaken,
            size = size,
            bucketId = bucketId ?: parentPath ?: "",
            bucketName = bucketName ?: parentPath?.substringAfterLast('/') ?: "",
            isVideo = isVideo,
            width = if (needsSwap) height else width,
            height = if (needsSwap) width else height
        )
    }

    override suspend fun getAllFolderPaths(): List<String> = withContext(Dispatchers.IO) {
        val paths = observeAllFolders().first().map { it.first }
        Log.d("CacheDebug", "Returning snapshot of folder paths: ${paths.size} items.")
        return@withContext paths
    }

    private suspend fun createMediaItemFromFile(file: File): MediaItem? = withContext(Dispatchers.IO) {
        try {
            // Filesystem fallback must apply the same gate as the
            // MediaStore queries: previously every non-video extension
            // became an "image", so a filtered-out constants.ts
            // re-entered here. Ambiguous .ts/.mts gets one retriever
            // probe (fallback paths only, never library loads): a
            // genuine transport stream reports dimensions/duration,
            // TypeScript source does not.
            val ambiguous = MediaClassification.isAmbiguousFileName(file.name)
            val supported = MediaClassification.isSupportedFileName(file.name)
            if (MediaClassification.isNonMediaFileName(file.name)) {
                return@withContext null
            }
            // Unknown/missing extension (e.g. extensionless media a
            // month session admitted on MIME, then moved): probe for
            // real image/video evidence below instead of reporting
            // the completed move as failed.
            val unknownExtension = !ambiguous && !supported
            val extension = file.extension.let { if (it.any(Char::isUpperCase)) it.lowercase(Locale.ROOT) else it }
            var isVideo = ambiguous || MediaClassification.isVideoFileName(file.name)
            var mimeType = when {
                ambiguous && extension != "ogg" -> "video/mp2t"
                ambiguous -> "video/ogg"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                    ?: "application/octet-stream"
            }
            if (unknownExtension) {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, options)
                if (options.outWidth > 0 && options.outHeight > 0) {
                    isVideo = false
                    mimeType = options.outMimeType ?: mimeType
                } else {
                    isVideo = true
                }
            }
            val uri = file.toUri()

            var width = 0
            var height = 0
            var durationMs = 0L

            if (isVideo) {
                try {
                    MediaMetadataRetriever().use { retriever ->
                        retriever.setDataSource(file.absolutePath)
                        val videoWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val videoHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        // Duration is only classification evidence
                        // for ambiguous/unknown names; skip the
                        // native call for known video extensions.
                        if (ambiguous || unknownExtension) {
                            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        }

                        if (rotation == 90 || rotation == 270) {
                            width = videoHeight
                            height = videoWidth
                        } else {
                            width = videoWidth
                            height = videoHeight
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(dimensionlogTag, "Failed to get dimensions for video: [redacted] (${e.javaClass.simpleName})")
                }
                if ((ambiguous || unknownExtension) &&
                    !(width > 0 && height > 0) && durationMs <= 0L
                ) {
                    return@withContext null
                }
            } else { // Is image
                try {
                    // Bounds only: decoding the full bitmap (previously via
                    // Coil Size.ORIGINAL) just to read two integers could
                    // allocate hundreds of MB for a single large photo.
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    width = options.outWidth.coerceAtLeast(0)
                    height = options.outHeight.coerceAtLeast(0)
                    // Match display orientation, as the video branch does.
                    val orientation = try {
                        ExifInterface(file.absolutePath)
                            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ExifInterface.ORIENTATION_NORMAL
                    }
                    if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                        orientation == ExifInterface.ORIENTATION_TRANSVERSE
                    ) {
                        val tmp = width; width = height; height = tmp
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(dimensionlogTag, "Failed to get dimensions for image. (${e.javaClass.simpleName})")
                }
            }

            val lastModified = file.lastModified()
            MediaItem(
                id = file.absolutePath,
                uri = uri,
                displayName = file.name,
                mimeType = mimeType,
                dateAdded = lastModified,
                dateModified = lastModified,
                size = file.length(),
                bucketId = file.parent ?: "",
                bucketName = file.parentFile?.name ?: "",
                isVideo = isVideo,
                width = width,
                height = height
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Failed to create MediaItem for file: [redacted] (${e.javaClass.simpleName})")
            null
        }
    }

    override suspend fun createNewFolder(
        folderName: String,
        parentDirectory: String?
    ): Result<String> {
        return try {
            // Nome = singolo segmento validato: niente "../../x", path
            // assoluti, separatori o nome riservato della trash dir.
            if (!OperazioniSicure.nomeSegmentoValido(folderName)) {
                return Result.failure(IllegalArgumentException("Invalid folder name"))
            }
            val baseGrezza = if (!parentDirectory.isNullOrBlank()) {
                File(parentDirectory)
            } else {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            }
            if (OperazioniSicure.contieneSegmentoTrash(baseGrezza.path)) {
                return Result.failure(IllegalArgumentException("Invalid parent folder"))
            }
            // Genitore contenuto nelle radici storage, senza symlink.
            val radici = DisposizioneFileImpl.radiciStorage(context)
            val baseDir = when (val v = OperazioniSicure
                .validaDestinazione(baseGrezza.path, radici)) {
                is OperazioniSicure.Validazione.Ok -> v.file
                else -> return Result.failure(
                    IllegalArgumentException("Parent folder outside storage roots")
                )
            }
            if (baseDir.exists() && !baseDir.isDirectory) {
                return Result.failure(Exception("Parent is not a directory"))
            }
            if (!baseDir.exists() && !OperazioniSicure.creaDirectorySicura(baseDir)) {
                return Result.failure(Exception("Failed to create parent directory"))
            }

            val newFolder = File(baseDir, folderName)
            when {
                java.nio.file.Files.isSymbolicLink(newFolder.toPath()) ->
                    Result.failure(Exception("Folder path is a symbolic link"))
                newFolder.isDirectory ->
                    // Gia' esistente come cartella vera: idempotente.
                    Result.success(newFolder.absolutePath)
                newFolder.exists() ->
                    // Esiste come file: mai falso successo.
                    Result.failure(Exception("A file with that name already exists"))
                OperazioniSicure.creaDirectorySicura(newFolder) -> {
                    fileOperationsHelper.scanPaths(listOf(newFolder.absolutePath))
                    Result.success(newFolder.absolutePath)
                }
                else ->
                    Result.failure(Exception("Failed to create directory"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isMediaFile(file: File): Boolean =
        MediaClassification.isSupportedFileName(file.name)

    override suspend fun moveMediaToFolder(mediaId: String, targetFolderId: String): MediaItem? {
        return withContext(Dispatchers.IO) {
            try {
                val sourceFile = findFileById(mediaId) ?: return@withContext null
                val newFile = FileManager.moveFile(sourceFile.absolutePath, targetFolderId)
                    ?: return@withContext null

                if (newFile.exists()) {
                    fileOperationsHelper.scanPaths(listOf(sourceFile.absolutePath, newFile.absolutePath))
                    createMediaItemFromFile(newFile)
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(logTag, "Operation failed (${e.javaClass.simpleName})")
                null
            }
        }
    }

    private fun findFileById(mediaId: String): File? {
        return try {
            val file = File(mediaId)
            if (file.exists() && file.isFile) {
                file
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Eliminazione = cestino, sempre. Delega al gateway unico
     * [com.cleansweep.data.disposizione.DisposizioneFile] con
     * [com.cleansweep.data.disposizione.Modo.Cestino]: gli item indicizzati
     * vengono spostati fisicamente nel cestino e solo dopo la riga indice
     * MediaStore viene rimossa; `contentResolver.delete` non e' mai il
     * meccanismo di eliminazione del contenuto (era il bypass del cestino).
     *
     * L'interfaccia storica restituisce Boolean, ma gli esiti restano per
     * item: successo solo se ogni item e' [Esito.Fatto] o [Esito.GiaAssente];
     * rifiuti (identita' cambiata, symlink, fuori radici), conflitti e
     * fallimenti rendono il risultato false senza convertirli in definitiva.
     */
    override suspend fun deleteMedia(items: List<MediaItem>): Boolean = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext true

        val esiti = fileOperationsHelper.eliminaNelCestino(items, Origine.MANUALE)
        check(esiti.size == items.size) { "Gateway returned ${esiti.size} outcomes for ${items.size} items" }

        val rimossi = mutableListOf<String>()
        var successo = true
        items.zip(esiti).forEach { (item, esito) ->
            when (esito) {
                is Esito.Fatto -> {
                    rimossi += item.id
                    if (esito.avvisi.isNotEmpty()) {
                        Log.w(logTag, "Trashed with ${esito.avvisi.size} warnings")
                    }
                }
                is Esito.GiaAssente -> rimossi += item.id
                is Esito.Conflitto -> {
                    successo = false
                    Log.w(logTag, "Trash conflict (${esito.javaClass.simpleName})")
                }
                is Esito.Rifiutato -> {
                    successo = false
                    Log.w(logTag, "Trash refused: ${esito.javaClass.simpleName}")
                }
                is Esito.Fallito -> {
                    successo = false
                    Log.w(logTag, "Trash failed (${esito.javaClass.simpleName})")
                }
            }
        }
        // Riallinea l'indice per i path effettivamente rimossi (il gateway
        // rimuove gia' la riga degli indicizzati; la scansione copre gli
        // avvisi RIGA_INDICE_NON_RIMOSSA e gli item non indicizzati).
        if (rimossi.isNotEmpty()) {
            fileOperationsHelper.scanPaths(rimossi)
        }
        Log.d(
            logTag,
            "deleteMedia via trash gateway: ${esiti.count { it is Esito.Fatto }} trashed, " +
                "${esiti.count { it is Esito.GiaAssente }} already absent, " +
                "${esiti.count { it is Esito.Rifiutato }} refused, " +
                "${esiti.count { it is Esito.Fallito }} failed of ${items.size}"
        )
        successo
    }

    override suspend fun moveMedia(
        mediaIds: List<String>,
        targetFolders: List<String>
    ): Map<String, MediaItem> {
        return withContext(Dispatchers.IO) {
            val result = mutableMapOf<String, MediaItem>()
            val pathsToScan = mutableListOf<String>()

            mediaIds.forEachIndexed { index, mediaId ->
                if (index < targetFolders.size) {
                    val mediaItem = moveMediaToFolder(mediaId, targetFolders[index])
                    if (mediaItem != null) {
                        result[mediaId] = mediaItem
                        pathsToScan.add(mediaId) // Original path
                        pathsToScan.add(mediaItem.id) // New path
                    }
                }
            }
            if (result.isNotEmpty()) {
                fileOperationsHelper.scanPaths(pathsToScan)
            }
            result
        }
    }

    override fun getRecentFolders(limit: Int): Flow<List<Pair<String, String>>> = flow {
        val recentFolders = mutableMapOf<String, Long>()
        val queue: Queue<File> = ArrayDeque()

        val root = Environment.getExternalStorageDirectory()
        if (root != null && root.exists()) {
            queue.add(root)
        }

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = queue.poll()
            if (directory == null || !directory.canRead() || directory.name.startsWith(".") || !isSafeDestination(
                    directory.absolutePath
                )
            ) continue

            getMostRecentFileInDirectory(directory)?.let {
                recentFolders[directory.absolutePath] = it.lastModified()
            }

            try {
                directory.listFiles { file -> file.isDirectory }?.forEach { subDir ->
                    queue.add(subDir)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(logTag, "Ignored failure (${e.javaClass.simpleName})")
            }
        }

        val sortedFolders = recentFolders.toList()
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first to File(it.first).name }

        emit(sortedFolders)
    }.flowOn(Dispatchers.IO)

    private fun getMostRecentFileInDirectory(directory: File): File? {
        return try {
            directory.listFiles()
                ?.filter { it.isFile && isMediaFile(it) }
                ?.maxByOrNull { it.lastModified() }
        } catch (e: SecurityException) {
            null
        }
    }

    override fun getFoldersSortedByRecentMedia(): Flow<List<Pair<String, String>>> {
        return getRecentFolders(50)
    }

    override suspend fun getFolderExistence(folderIds: Set<String>): Map<String, Boolean> {
        return withContext(Dispatchers.IO) {
            folderIds.associateWith { folderId ->
                try {
                    File(folderId).exists()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
        }
    }

    override suspend fun getFolderNames(folderIds: Set<String>): Map<String, String> {
        return withContext(Dispatchers.IO) {
            folderIds.associateWith { path ->
                try {
                    File(path).name
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    path
                }
            }
        }
    }

    private fun isSafeDestination(folderPath: String): Boolean {
        val externalStoragePath = Environment.getExternalStorageDirectory().absolutePath
        val androidDataPath = "$externalStoragePath/Android"
        return !folderPath.startsWith(androidDataPath, ignoreCase = true)
    }

    override suspend fun getFoldersFromPaths(folderPaths: Set<String>): List<Pair<String, String>> {
        return withContext(Dispatchers.IO) {
            folderPaths.mapNotNull { path ->
                try {
                    val file = File(path)
                    if (file.exists() && file.isDirectory) {
                        path to file.name
                    } else {
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    private fun isConventionalSystemChildFolder(folder: File, standardPaths: Set<String>): Boolean {
        val conventionalNames = setOf("camera", "screenshots", "restored")
        val parentPath = folder.parent ?: return false
        return parentPath in standardPaths && folder.name.lowercase(Locale.ROOT) in conventionalNames
    }
    override suspend fun hasCache(): Boolean = withContext(Dispatchers.IO) {
        return@withContext folderDetailsDao.hasAny()
    }

    override suspend fun getInitialFolderDetails(): List<FolderDetails> = withContext(Dispatchers.IO) {
        val dbCache = folderDetailsDao.getAll().first()
        if (dbCache.isNotEmpty()) {
            return@withContext dbCache
                .filter { it.itemCount > 0 }
                .map { it.toFolderDetails() }
        } else {
            // First launch scenario: no cache exists. Trigger a blocking scan to populate it.
            return@withContext getMediaFoldersWithDetails(forceRefresh = true)
        }
    }

    override suspend fun getMediaFoldersWithDetails(forceRefresh: Boolean): List<FolderDetails> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                val dbCache = folderDetailsDao.getAll().first()
                if (dbCache.isNotEmpty()) {
                    Log.d("CacheDebug", "L2 Cache Hit: Returning folder details from database.")
                    val details = dbCache.map { it.toFolderDetails() }.filter { it.itemCount > 0 }
                    folderDetailsCache = details
                    return@withContext details
                }
            }

            Log.d("CacheDebug", "Force refresh or empty cache. Starting two-stage scan.")
            // STAGE 1: Scan for media folders and atomically replace the cache.
            val mediaFolders = scanAndCacheMediaFolders()

            // STAGE 2: Launch a background, fire-and-forget task to find all other folders.
            externalScope.launch {
                scanAndCacheNonMediaFolders()
            }
            return@withContext mediaFolders
        }

    override fun observeMediaFoldersWithDetails(): Flow<List<FolderDetails>> =
        folderDetailsDao.getAll()
            .map { cacheList ->
                cacheList
                    .filter { it.itemCount > 0 }
                    .map { it.toFolderDetails() }
            }
            .flowOn(Dispatchers.IO)

    /**
     * STAGE 1 of the scan. Finds only folders containing media, calculates their details,
     * saves them to the database, and returns the result. This is the fast path for the UI.
     * This now uses the atomic replaceAll to prevent flicker.
     */
    private suspend fun scanAndCacheMediaFolders(): List<FolderDetails> = withContext(Dispatchers.IO) {
        val (finalDetailsList, discoveredFiles) = performSinglePassFileSystemScan()
        Log.d("CacheDebug", "Scan Stage 1 (Media) complete. Found ${finalDetailsList.size} folders.")

        lastFileDiscoveryCache = discoveredFiles
        folderDetailsCache = finalDetailsList

        // The atomic replaceAll in the DAO prevents flicker. If no folders are found,
        // it will correctly clear the cache.
        folderDetailsDao.replaceAll(finalDetailsList.map { it.toFolderDetailsCache() })

        return@withContext finalDetailsList
    }

    /**
     * STAGE 2 of the scan. Finds all folders that are viable move targets (empty or contain only other folders).
     * This runs in the background and updates the cache to make it fully comprehensive for features like FolderSearchManager.
     */
    private suspend fun scanAndCacheNonMediaFolders() = withContext(Dispatchers.IO) {
        Log.d("CacheDebug", "Scan Stage 2 (Target Folders) started...")
        val targetFolders = findViableTargetFolders()
        if (targetFolders.isNotEmpty()) {
            val cacheEntries = targetFolders.map { (path, name) ->
                FolderDetailsCache(
                    path = path,
                    name = name,
                    itemCount = 0,
                    totalSize = 0,
                    isSystemFolder = false // Default for non-media folders
                )
            }
            folderDetailsDao.upsertAll(cacheEntries)
            Log.d("CacheDebug", "Scan Stage 2 complete. Cached ${cacheEntries.size} additional target folders.")
        } else {
            Log.d("CacheDebug", "Scan Stage 2 complete. No new target folders found.")
        }
    }

    private suspend fun findViableTargetFolders(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val targetFolders = mutableListOf<Pair<String, String>>()
        val queue: Queue<File> = ArrayDeque()

        Environment.getExternalStorageDirectory()?.let { queue.add(it) }

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = queue.poll() ?: continue

            // Basic safety and exclusion checks
            if (!directory.exists() || !directory.canRead() || directory.name.startsWith(".") || !isSafeDestination(directory.absolutePath)) {
                continue
            }

            // Exclude translated 'To Edit' folder
            if (directory.name == localizedToEditFolderName) {
                continue
            }

            try {
                val files = directory.listFiles()
                if (files != null) {
                    // Check if the directory itself contains any files. If so, it's not a viable target.
                    if (files.none { it.isFile }) {
                        targetFolders.add(directory.absolutePath to directory.name)
                    }

                    // Add all subdirectories to the queue for traversal, regardless of the parent's status.
                    files.filter { it.isDirectory }.forEach { queue.add(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(logTag, "findViableTargetFolders: Failed to access directory: [redacted] (${e.javaClass.simpleName})")
            }
        }
        return@withContext targetFolders
    }

    /**
     * Performs a highly efficient, single-pass scan of the file system to discover all media
     * folders and calculate their details simultaneously.
     *
     * @return A Pair containing the list of discovered [FolderDetails] and a flat list of all [File] objects found.
     */
    private suspend fun performSinglePassFileSystemScan(): Pair<List<FolderDetails>, List<File>> = withContext(Dispatchers.IO) {
        val processedPaths = preferencesRepository.processedMediaPathsFlow.first()
        val permanentlySortedFolders = preferencesRepository.permanentlySortedFoldersFlow.first()
        val standardSystemDirectoryPaths = getStandardSystemDirectoryPaths()
        val primarySystemPaths = getPrimarySystemDirectoryPaths()

        // Map: Folder Path -> Pair(Mutable List of Files, isMediaFolder)
        val folderContents = mutableMapOf<String, Pair<MutableList<File>, Boolean>>()
        val allDiscoveredFiles = mutableListOf<File>()
        val queue: Queue<File> = ArrayDeque()

        Environment.getExternalStorageDirectory()?.let { queue.add(it) }

        // Phase 1: Discover all files and categorize them by parent folder in a single traversal.
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = queue.poll() ?: continue

            // Check using translated folder name for exclusion
            if (directory.name == localizedToEditFolderName || !directory.exists() || !directory.canRead() || directory.name.startsWith(".") || !isSafeDestination(directory.absolutePath)) {
                continue
            }

            try {
                val files = directory.listFiles()
                if (files.isNullOrEmpty()) continue

                for (file in files) {
                    if (file.isDirectory) {
                        queue.add(file)
                    } else {
                        val parentPath = file.parent ?: continue
                        val entry = folderContents.getOrPut(parentPath) { Pair(mutableListOf(), false) }
                        entry.first.add(file)
                        // If we find even one media file, mark the folder as a media folder.
                        if (!entry.second && isMediaFile(file)) {
                            folderContents[parentPath] = entry.copy(second = true)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(logTag, "Failed to access directory during single-pass scan: [redacted] (${e.javaClass.simpleName})")
            }
        }

        // Phase 2: Process the collected data into FolderDetails, filtering and calculating stats.
        val folderDetailsList = mutableListOf<FolderDetails>()
        folderContents.entries
            .filter { it.value.second } // Only process folders that were marked as containing media.
            .forEach { (folderPath, content) ->
                if (folderPath in permanentlySortedFolders) return@forEach // Skip permanently sorted folders.

                val folderFile = File(folderPath)
                var itemCount = 0
                var totalSize = 0L

                content.first.forEach { file ->
                    if (isMediaFile(file)) {
                        allDiscoveredFiles.add(file)
                        if (file.absolutePath !in processedPaths) {
                            itemCount++
                            totalSize += file.length()
                        }
                    }
                }

                if (itemCount > 0) {
                    val isSystem = folderPath in standardSystemDirectoryPaths || isConventionalSystemChildFolder(folderFile, standardSystemDirectoryPaths)
                    val isPrimarySystem = folderPath in primarySystemPaths
                    folderDetailsList.add(
                        FolderDetails(
                            path = folderPath,
                            name = folderFile.name,
                            itemCount = itemCount,
                            totalSize = totalSize,
                            isSystemFolder = isSystem,
                            isPrimarySystemFolder = isPrimarySystem
                        )
                    )
                }
            }
        return@withContext Pair(folderDetailsList, allDiscoveredFiles)
    }

    override suspend fun handleFolderRename(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        val oldCacheEntry = folderDetailsDao.getFolderByPath(oldPath)
        if (oldCacheEntry != null) {
            folderDetailsDao.deleteByPath(listOf(oldPath))
            val newName = File(newPath).name
            val newCacheEntry = oldCacheEntry.copy(path = newPath, name = newName)
            folderDetailsDao.upsert(newCacheEntry)
        }
        fileOperationsHelper.scanPaths(listOf(oldPath, newPath))
    }

    override suspend fun handleFolderMove(sourcePath: String, destinationPath: String) = withContext(Dispatchers.IO) {
        // 1. Remove the source folder from the cache as it's now empty and deleted.
        folderDetailsDao.deleteByPath(listOf(sourcePath))

        // 2. Rescan the destination folder to update its details.
        rescanSingleFolderAndUpdateCache(destinationPath)

        // 3. Notify MediaStore about the changes.
        fileOperationsHelper.scanPaths(listOf(sourcePath, destinationPath))
    }

    private suspend fun rescanSingleFolderAndUpdateCache(folderPath: String) {
        val folderFile = File(folderPath)
        if (!folderFile.exists() || !folderFile.isDirectory) {
            // If the folder doesn't exist anymore, ensure it's removed from cache.
            folderDetailsDao.deleteByPath(listOf(folderPath))
            return
        }

        var itemCount = 0
        var totalSize = 0L
        val processedPaths = preferencesRepository.processedMediaPathsFlow.first()

        try {
            folderFile.listFiles()?.forEach { file ->
                if (file.isFile && isMediaFile(file)) {
                    if (file.absolutePath !in processedPaths) {
                        itemCount++
                        totalSize += file.length()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Could not list files in [redacted] during single rescan (${e.javaClass.simpleName})")
        }

        if (itemCount > 0) {
            val standardSystemDirectoryPaths = getStandardSystemDirectoryPaths()
            val primarySystemPaths = getPrimarySystemDirectoryPaths()
            val isSystem = folderPath in standardSystemDirectoryPaths || isConventionalSystemChildFolder(folderFile, standardSystemDirectoryPaths)
            val isPrimarySystem = folderPath in primarySystemPaths
            val details = FolderDetails(
                path = folderPath,
                name = folderFile.name,
                itemCount = itemCount,
                totalSize = totalSize,
                isSystemFolder = isSystem,
                isPrimarySystemFolder = isPrimarySystem
            )
            folderDetailsDao.upsert(details.toFolderDetailsCache())
        } else {
            // If no media is left, remove it from the cache.
            folderDetailsDao.deleteByPath(listOf(folderPath))
        }
    }


    override suspend fun isDirectory(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            File(path).isDirectory
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun getSubdirectories(path: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.isDirectory) return@withContext emptyList()

            file.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
                ?.map { it.absolutePath }
                ?.sorted()
                ?: emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun getPrimarySystemDirectoryPaths(): Set<String> {
        val primarySystemRootPaths = setOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_ALARMS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_NOTIFICATIONS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_AUDIOBOOKS)
        ).mapNotNull { it?.absolutePath }.toSet()

        val dcimDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)

        val primarySystemSubFolderPaths = setOf(
            File(dcimDir, "Camera").absolutePath,
            File(picturesDir, "Screenshots").absolutePath
        )

        return primarySystemRootPaths + primarySystemSubFolderPaths
    }

    private fun getStandardSystemDirectoryPaths(): Set<String> {
        return setOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_SCREENSHOTS),
        ).mapNotNull { it?.absolutePath }.toSet()
    }

    override suspend fun getFoldersWithProcessedMedia(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val processedFolders = preferencesRepository.processedMediaPathsFlow.first()
            .mapNotNull { path ->
                try {
                    File(path).parent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }

        val permanentlySorted = preferencesRepository.permanentlySortedFoldersFlow.first()

        val allHiddenFolderPaths = (processedFolders + permanentlySorted).distinct()

        return@withContext allHiddenFolderPaths.mapNotNull { path ->
            try {
                path to File(path).name
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }.sortedBy { it.second.lowercase(Locale.ROOT) }
    }

    override suspend fun getUnindexedMediaPaths(): List<String> = withContext(Dispatchers.IO) {
        Log.d(logTag, "Starting scan for unindexed media paths.")
        val fileSystemPaths = getAllMediaFilePaths()
        val mediaStorePaths = getMediaStoreKnownPaths()
        val unindexedPaths = fileSystemPaths - mediaStorePaths
        Log.d(logTag, "Differential check found ${unindexedPaths.size} unindexed paths.")
        return@withContext unindexedPaths.toList()
    }

    override suspend fun getMediaStoreKnownPaths(): Set<String> = withContext(Dispatchers.IO) {
        val mediaStorePaths = mutableSetOf<String>()
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
        val selectionArgs = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        )
        try {
            context.contentResolver.query(externalFilesUri, projection, selection, selectionArgs, null)?.use { cursor ->
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext()) {
                    cursor.getString(dataColumn)?.let { path ->
                        // Path-only projection: still drop known
                        // non-media and ambiguous .ts/.mts names so
                        // indexing counts never treat source files
                        // as known media.
                        if (MediaClassification.isPotentiallyMediaPath(path)) {
                            mediaStorePaths.add(path)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Failed to query MediaStore for all paths (${e.javaClass.simpleName})")
        }
        return@withContext mediaStorePaths
    }

    override suspend fun getAllMediaFilePaths(): Set<String> = withContext(Dispatchers.IO) {
        val fileSystemPaths = mutableSetOf<String>()
        val queue: Queue<File> = ArrayDeque()
        Environment.getExternalStorageDirectory()?.let { queue.add(it) }

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = queue.poll() ?: continue

            if (!directory.exists() || !directory.canRead() || directory.name.startsWith(".") || !isSafeDestination(directory.absolutePath)) {
                continue
            }

            try {
                val files = directory.listFiles()
                if (files.isNullOrEmpty()) continue

                for (file in files) {
                    if (file.isDirectory) {
                        queue.add(file)
                    } else if (isMediaFile(file)) {
                        fileSystemPaths.add(file.absolutePath)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(logTag, "Could not access or list files in: [redacted] (${e.javaClass.simpleName})")
            }
        }
        return@withContext fileSystemPaths
    }


    private fun FolderDetailsCache.toFolderDetails(): FolderDetails {
        // This conversion is mainly for observers that might see data before a full scan enrichment.
        // We perform the check here for completeness.
        val primarySystemPaths = getPrimarySystemDirectoryPaths()
        return FolderDetails(
            path = this.path,
            name = this.name,
            itemCount = this.itemCount,
            totalSize = this.totalSize,
            isSystemFolder = this.isSystemFolder,
            isPrimarySystemFolder = this.path in primarySystemPaths
        )
    }

    private fun FolderDetails.toFolderDetailsCache(): FolderDetailsCache = FolderDetailsCache(
        path = this.path,
        name = this.name,
        itemCount = this.itemCount,
        totalSize = this.totalSize,
        isSystemFolder = this.isSystemFolder
    )

    override fun observeAllFolders(): Flow<List<Pair<String, String>>> {
        // The complete, unified list from the single source of truth.
        return folderDetailsDao.getAll().map { cacheList ->
            cacheList
                .map { it.path to it.name }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }

    override suspend fun scanFolders(folderPaths: List<String>) {
        fileOperationsHelper.scanPaths(folderPaths)
    }

    override suspend fun scanPathsAndWait(paths: List<String>): Boolean = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext true
        Log.d(logTag, "Requesting synchronous MediaScanner for paths: [redacted]")

        return@withContext suspendCancellableCoroutine { continuation ->
            val pathsToScan = paths.toTypedArray()
            val scanCount = AtomicInteger(paths.size)

            val listener = MediaScannerConnection.OnScanCompletedListener { path, uri ->
                Log.d(logTag, "MediaScanner finished for [redacted]. New URI: [redacted]")
                if (scanCount.decrementAndGet() == 0) {
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }
            }

            continuation.invokeOnCancellation {
                // The coroutine was cancelled. We don't need to do anything special here as
                // the MediaScannerConnection is fire-and-forget from the API perspective.
            }

            try {
                MediaScannerConnection.scanFile(context, pathsToScan, null, listener)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(logTag, "MediaScannerConnection.scanFile threw an exception (${e.javaClass.simpleName})")
                if (continuation.isActive) {
                    continuation.resume(false)
                }
            }
        }
    }

    override suspend fun getMediaItemsFromPaths(paths: List<String>): List<MediaItem> = withContext(Dispatchers.IO) {
        val mediaItems = mutableListOf<MediaItem>()
        if (paths.isEmpty()) return@withContext emptyList()

        // Targeted DATA IN query (C2), not a whole-library scan.
        // Distinct for the query only: the loop below still walks the
        // caller's list as given, duplicates included, as before.
        val mediaStoreData = getMediaStoreDataForPaths(paths.distinct())

        paths.forEach { path ->
            val file = File(path)
            if (file.exists()) {
                val cache = mediaStoreData[path]
                if (cache != null) {
                    mediaItems.add(createMediaItemFromMediaStore(file, cache))
                } else {
                    // Fallback for files that might not have made it into the cache yet
                    createMediaItemFromFile(file)?.let { mediaItems.add(it) }
                }
            }
        }

        if (mediaItems.size != paths.size) {
            Log.w(logTag, "Path-to-MediaItem conversion mismatch. In: ${paths.size}, Out: ${mediaItems.size}. Some files may not be in MediaStore or failed to convert.")
        }
        return@withContext mediaItems
    }

    override suspend fun removeFoldersFromCache(paths: Set<String>) = withContext(Dispatchers.IO) {
        if (paths.isNotEmpty()) {
            Log.d("CacheDebug", "Surgically removing ${paths.size} folders from cache: [redacted]")
            folderDetailsDao.deleteByPath(paths.toList())
        }
    }

    override suspend fun getIndexingStatus(): IndexingStatus = withContext(Dispatchers.IO) {
        val fileSystemPaths = getAllMediaFilePaths()
        val mediaStorePaths = getMediaStoreKnownPaths()

        val totalInFileSystem = fileSystemPaths.size
        val indexedInMediaStore = mediaStorePaths.intersect(fileSystemPaths).size

        return@withContext IndexingStatus(indexed = indexedInMediaStore, total = totalInFileSystem)
    }


    override suspend fun triggerFullMediaStoreScan(): Boolean = withContext(Dispatchers.IO) {
        val unindexedPaths = getUnindexedMediaPaths()
        if (unindexedPaths.isEmpty()) {
            Log.d(logTag, "Triggering full scan: No unindexed media found.")
            return@withContext true
        }
        Log.d(logTag, "Triggering full scan for ${unindexedPaths.size} items.")
        return@withContext scanPathsAndWait(unindexedPaths)
    }

    private companion object {
        /** Paths per `DATA IN (...)` chunk (C2), under SQLite limits. */
        const val MEDIASTORE_PATH_CHUNK = 400
        const val FOLDER_CHECK_THROTTLE_MS = 5 * 60 * 1000L
    }
}
