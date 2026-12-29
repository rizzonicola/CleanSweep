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

package com.cleansweep.util

import android.content.Context
import android.os.Build
import android.util.Log
import android.util.Size
import com.cleansweep.domain.repository.MediaRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThumbnailPrewarmer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository
) {
    private val contentResolver = context.contentResolver
    private val logTag ="ThumbnailPrewarmer"

    // One prewarm at a time process-wide (C2): a folder session and
    // the proactive worker (or two sessions) must not run concurrent
    // MediaStore scans + thumbnail bursts against each other. The
    // swiper additionally coalesces its per-batch calls into one
    // queue, so this mutex is the cross-caller safety net, not the
    // session's queue.
    private val prewarmMutex = Mutex()

    /**
     * A robust, multi-step process to ensure newly discovered media files are fully indexed
     * in the MediaStore, including their crucial thumbnails.
     *
     * This process is designed to overcome the lazy, asynchronous nature of MediaStore scanning.
     *
     * @param filePaths A list of absolute paths for the media files to be indexed and pre-warmed.
     */
    suspend fun prewarm(filePaths: List<String>) {
        if (filePaths.isEmpty()) {
            return
        }
        prewarmMutex.withLock { prewarmLocked(filePaths) }
    }

    private suspend fun prewarmLocked(filePaths: List<String>) {
        // Bounded per call: an unbounded list meant an unbounded scan +
        // thumbnail generation burst. Leftovers stay unindexed and are
        // picked up by the next scheduled run.
        val batch = filePaths.distinct().take(MAX_ITEMS_PER_CALL)

        withContext(Dispatchers.IO) {
            Log.d(logTag, "Starting pre-warm process for ${batch.size} of ${filePaths.size} files.")

            // Step 1: Scan files and wait for MediaStore to acknowledge them.
            // This is critical to get a content:// URI.
            val scanSuccess = mediaRepository.scanPathsAndWait(batch)
            if (!scanSuccess) {
                Log.e(logTag, "Pre-warm failed: scanPathsAndWait returned false.")
                return@withContext
            }
            Log.d(logTag, "Scan successful. Fetching refreshed media items.")

            // Step 2: Fetch the full MediaItem objects, which should now have content:// URIs.
            val mediaItems = mediaRepository.getMediaItemsFromPaths(batch)
            if (mediaItems.isEmpty()) {
                Log.w(logTag, "Pre-warm warning: No media items found after successful scan.")
                return@withContext
            }

            // Step 3: For each item with a content URI, explicitly load its thumbnail.
            // This forces the system to generate and cache it if it doesn't exist.
            // Limited parallelism: loadThumbnail is IPC + decode work;
            // serial was slow, unbounded would thrash the media provider.
            val semaphore = Semaphore(MAX_PARALLEL_THUMBNAILS)
            val prewarmedCount = coroutineScope {
                mediaItems
                    .filter { it.uri.scheme == "content" }
                    .map { item ->
                        async {
                            semaphore.withPermit {
                                try {
                                    // Discard the result; the call forces generation.
                                    contentResolver.loadThumbnail(item.uri, Size(256, 256), null)
                                    1
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    // Corrupt file, already deleted, etc.
                                    Log.w(logTag, "Failed to pre-warm a thumbnail. (${e.javaClass.simpleName})")
                                    0
                                }
                            }
                        }
                    }
                    .awaitAll()
                    .sum()
            }
            Log.d(logTag, "Pre-warm process complete. Successfully pre-warmed $prewarmedCount of ${mediaItems.size} items.")
        }
    }

    companion object {
        const val MAX_ITEMS_PER_CALL = 500
        const val MAX_PARALLEL_THUMBNAILS = 4
    }
}