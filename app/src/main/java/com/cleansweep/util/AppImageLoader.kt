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
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.allowRgb565
import coil3.request.crossfade

/**
 * The single process-wide [ImageLoader].
 *
 * Previously three loaders coexisted (Coil singleton from the Application,
 * the Hilt-provided loader and a GIF loader), each with its own memory cache
 * and two of them pointing at the same disk-cache directory. That wasted
 * memory, duplicated decodes and let the caches evict each other's entries.
 * Every consumer — Coil's singleton, Hilt injection and the GIF qualifier —
 * now shares this instance and therefore one bounded memory + disk cache.
 *
 * Animated GIF/WebP and video thumbnails come from Coil 3's ServiceLoader
 * decoders registered by coil-gif and coil-video.
 */
object AppImageLoader {

    /** Disk-cache ceiling. Was 512 MB on one loader, unbounded defaults on the others. */
    private const val DISK_CACHE_MAX_BYTES = 256L * 1024 * 1024

    /** Fraction of the app memory class reserved for decoded bitmaps. */
    private const val MEMORY_CACHE_PERCENT = 0.20

    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader =
        instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

    private fun build(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .crossfade(true)
            .allowRgb565(true)
            .build()
}
