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
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.cleansweep.data.model.MediaItem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A utility class for pre-warming Coil's memory cache with image thumbnails.
 *
 * This singleton can be injected anywhere in the app to proactively load images
 * into memory, ensuring they are available instantly when the UI needs to display them.
 * This is particularly useful for improving the perceived performance of lists or grids
 * of images that are about to be displayed.
 */
@Singleton
class CoilPreloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader
) {

    // Recently enqueued (uri, size) pairs, eldest first (R7). The
    // swiper prewarms the next 3 items on every decision, so
    // consecutive calls overlap by 2: without cross-call dedup each
    // swipe enqueued 3-4 requests, most of them repeats of the
    // previous swipe. Bounded: an item evicted from Coil's cache
    // long after prewarming can be prewarmed again once it falls out
    // of this window; the UI loads on demand regardless.
    private val recentPreloads = LinkedHashSet<Pair<android.net.Uri, Int>>()

    /**
     * Enqueues low-priority image requests for a list of media items.
     * The results of these requests are discarded; the sole purpose is to populate
     * Coil's memory cache.
     *
     * @param mediaItems A list of [MediaItem] objects whose thumbnails should be preloaded.
     * @param sizePx Decode size; callers that know their consumer's
     * exact pixel size (e.g. the swiper strip) pass it so the warmed
     * memory-cache entry is the one the UI will actually hit (R7).
     */
    fun preload(mediaItems: List<MediaItem>, sizePx: Int = THUMBNAIL_SIZE_PX) {
        if (mediaItems.isEmpty()) return

        // Bounded thumbnail preload only. Callers pass whole result sets
        // (e.g. every duplicate group); enqueueing all of them at original
        // size decoded full-resolution bitmaps nobody was about to see and
        // evicted the useful entries from the memory cache. The UI requests
        // the display size itself when an item is actually shown.
        // Stop after MAX_PRELOAD_ITEMS unique URIs instead of de-duplicating
        // the caller's whole result set first (same first-60-unique result).
        val size = sizePx.coerceAtLeast(1)
        val toEnqueue = mutableListOf<android.net.Uri>()
        synchronized(recentPreloads) {
            val seenUris = HashSet<android.net.Uri>(MAX_PRELOAD_ITEMS)
            for (item in mediaItems) {
                if (seenUris.size >= MAX_PRELOAD_ITEMS) break
                if (!seenUris.add(item.uri)) continue
                if (!recentPreloads.add(item.uri to size)) continue
                toEnqueue += item.uri
            }
            while (recentPreloads.size > MAX_RECENT_PRELOADS) {
                recentPreloads.remove(recentPreloads.first())
            }
        }
        for (uri in toEnqueue) {
            val request = ImageRequest.Builder(context)
                .data(uri)
                .size(size, size)
                .target(null)
                .build()
            imageLoader.enqueue(request)
        }
    }

    companion object {
        /** Items beyond this are loaded on demand by the UI. */
        const val MAX_PRELOAD_ITEMS = 60
        const val THUMBNAIL_SIZE_PX = 256

        /** Cross-call dedup window (R7). */
        const val MAX_RECENT_PRELOADS = 64
    }
}
