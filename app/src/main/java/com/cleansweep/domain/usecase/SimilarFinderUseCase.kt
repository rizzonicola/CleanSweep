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

package com.cleansweep.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.Log
import android.util.Size
import androidx.core.graphics.scale
import com.cleansweep.data.db.dao.PHashDao
import com.cleansweep.data.db.entity.PHashCache
import com.cleansweep.data.db.entity.SimilarityDenial
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.SimilarityThresholdLevel
import com.cleansweep.domain.model.SimilarGroup
import com.cleansweep.domain.repository.DuplicatesRepository
import com.cleansweep.domain.util.PHashUtil
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class SimilarFinderUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pHashDao: PHashDao,
    private val preferencesRepository: PreferencesRepository,
    private val duplicatesRepository: DuplicatesRepository
) {
    private val TAG = "SimilarMediaFinder"

    /**
     * Data class to hold the results of the scan, including skipped files.
     */
    data class SimilarScanResult(
        val groups: List<SimilarGroup>,
        val skippedFilePaths: List<String>
    )

    private data class ParsedImageHash(val hash: ULong, val histogram: IntArray, val fileModifiedMs: Long)

    private data class ParsedVideoHash(
        val frameHashes: List<ULong>,
        val informativeFrames: List<Boolean>,
        val durationMs: Long,
        val aspectRatioMilli: Int,
        val fileModifiedMs: Long
    )

    private data class ImageNode(val path: String, val parsed: ParsedImageHash)
    private data class VideoNode(val path: String, val parsed: ParsedVideoHash)
    private data class VideoFrames(
        val bitmaps: List<Bitmap>,
        val durationMs: Long,
        val aspectRatioMilli: Int
    )

    private object ColorHistogramUtil {
        private const val BINS_PER_CHANNEL = 4
        private const val HISTOGRAM_SIZE = BINS_PER_CHANNEL * BINS_PER_CHANNEL * BINS_PER_CHANNEL
        private const val QUANTIZATION_FACTOR = 256 / BINS_PER_CHANNEL
        private const val EXPECTED_PIXEL_COUNT = 16 * 16

        fun generateHistogramString(bitmap: Bitmap): String {
            val scaledBitmap = bitmap.scale(16, 16)
            try {
                val histogram = IntArray(HISTOGRAM_SIZE)
                val pixels = IntArray(scaledBitmap.width * scaledBitmap.height)
                scaledBitmap.getPixels(pixels, 0, scaledBitmap.width, 0, 0, scaledBitmap.width, scaledBitmap.height)

                for (pixel in pixels) {
                    val r = Color.red(pixel) / QUANTIZATION_FACTOR
                    val g = Color.green(pixel) / QUANTIZATION_FACTOR
                    val b = Color.blue(pixel) / QUANTIZATION_FACTOR
                    val index = (r * BINS_PER_CHANNEL + g) * BINS_PER_CHANNEL + b
                    histogram[index]++
                }
                return histogram.joinToString(",")
            } finally {
                if (scaledBitmap !== bitmap && !scaledBitmap.isRecycled) scaledBitmap.recycle()
            }
        }

        /** Strict validation: corrupt/legacy histograms are never trusted. */
        fun parseHistogramOrNull(histogram: String?): IntArray? {
            if (histogram.isNullOrBlank()) return null
            val parts = histogram.split(',')
            if (parts.size != HISTOGRAM_SIZE) return null
            val values = IntArray(HISTOGRAM_SIZE)
            var total = 0
            for ((index, part) in parts.withIndex()) {
                val value = part.toIntOrNull() ?: return null
                if (value < 0 || value > EXPECTED_PIXEL_COUNT) return null
                values[index] = value
                total += value
            }
            return if (total == EXPECTED_PIXEL_COUNT) values else null
        }

        fun areHistogramsSimilar(histA: IntArray, histB: IntArray, threshold: Double): Boolean {
            // Parsed once at node construction; previously both histogram
            // strings were re-split/re-parsed on every candidate comparison.
            var intersection = 0
            for (i in 0 until HISTOGRAM_SIZE) {
                intersection += min(histA[i], histB[i])
            }
            val normalizedIntersection = (2.0 * intersection) / (EXPECTED_PIXEL_COUNT + EXPECTED_PIXEL_COUNT)
            return 1.0 - normalizedIntersection <= threshold
        }
    }

    /**
     * Scans the provided media items and finds groups that are visually similar.
     *
     * [pathsToExclude] must contain every path already present in an exact
     * duplicate group: excluded paths are never hashed for grouping, never
     * returned in a similar group, and their cache rows are left untouched.
     * Each returned item belongs to at most one similar group.
     */
    suspend fun findSimilar(
        allMediaItems: List<MediaItem>,
        onProgress: (itemsProcessed: Int) -> Unit,
        pathsToExclude: Set<String> = emptySet()
    ): SimilarScanResult = withContext(Dispatchers.Default) {
        Log.d(TAG, "Starting similar media scan.")

        val distinctItems = allMediaItems.distinctBy { it.id }
        if (distinctItems.isEmpty()) {
            onProgress(0)
            return@withContext SimilarScanResult(emptyList(), emptyList())
        }

        val mediaToProcess = distinctItems.filter { it.id !in pathsToExclude }
        // Scoped lookup only: exact-excluded and out-of-scope rows are
        // neither loaded nor touched.
        val pHashCache = pHashDao
            .getHashesByPaths(mediaToProcess.map { it.id })
            .associateBy { it.filePath }

        // Only current, in-scope, metadata-matching, version-valid cache rows
        // may influence grouping. Legacy (unversioned), corrupt, stale and
        // out-of-scope rows are ignored here and rehashed if in scope; they
        // are never purged just for being outside this scan's scope.
        val validCachedHashes = mutableMapOf<String, PHashCache>()
        val itemsToHash = mutableListOf<MediaItem>()
        for (mediaItem in mediaToProcess) {
            val cached = pHashCache[mediaItem.id]
            if (cached != null && isCacheEntryUsable(mediaItem, cached)) {
                validCachedHashes[mediaItem.id] = cached
            } else {
                itemsToHash.add(mediaItem)
            }
        }

        val skippedFiles = mutableListOf<String>()
        val fullHashMap = validCachedHashes.toMutableMap()
        if (itemsToHash.isNotEmpty()) {
            val hashingResult = processInParallel(itemsToHash, onProgress)
            skippedFiles.addAll(hashingResult.skippedFilePaths)
            if (hashingResult.newHashes.isNotEmpty()) {
                pHashDao.upsertHashes(hashingResult.newHashes)
                hashingResult.newHashes.forEach { fullHashMap[it.filePath] = it }
            }
        }

        // Cached and exact-excluded items count as processed for progress.
        val remainingCount = distinctItems.size - itemsToHash.size
        if (remainingCount > 0) {
            onProgress(remainingCount)
        }

        val similarityLevel = preferencesRepository.similarityThresholdLevelFlow.first()
        val denialKeys = duplicatesRepository.getSimilarityDenialKeys()
        val mediaByPath = mediaToProcess.associateBy { it.id }

        val finalGroups = groupSimilarMedia(fullHashMap, mediaByPath, similarityLevel, denialKeys)

        Log.d(TAG, "Similar media scan finished.")
        SimilarScanResult(finalGroups, skippedFiles.distinct())
    }

    /**
     * Cache format v2, encoded in the existing p_hash column so no schema
     * migration is needed:
     *  - image: `v2:i:<16 hex>:<fileModifiedMs>`
     *  - video: `v2:v:<hex>,<hex>,<hex>:<durationMs>:<aspectMilli>:<quality bits>:<fileModifiedMs>`
     * The real file mtime is part of the fingerprint because MediaStore
     * dateModified granularity can hide a same-size replacement.
     * Anything else (including every pre-v2 row) is stale by definition and
     * must be rehashed before it can group anything.
     */
    private fun isCacheEntryUsable(mediaItem: MediaItem, cached: PHashCache): Boolean {
        if (cached.filePath != mediaItem.id) return false
        if (cached.lastModified != mediaItem.dateModified || cached.size != mediaItem.size) return false
        val file = File(mediaItem.id)
        if (file.isFile && file.length() != mediaItem.size) return false
        val fingerprintMs = if (mediaItem.isVideo) {
            parseVideoHash(cached.pHash)?.fileModifiedMs
        } else {
            parseImageHash(cached)?.fileModifiedMs
        } ?: return false
        // 0 means the file was not stat-able at hash time; then the
        // MediaStore metadata above is the only available fingerprint.
        return fingerprintMs == 0L || !file.isFile || file.lastModified() == fingerprintMs
    }

    private fun parseImageHash(cached: PHashCache): ParsedImageHash? {
        val parts = cached.pHash.split(':')
        if (parts.size != 4 || parts[0] != CACHE_VERSION || parts[1] != "i") return null
        val hash = PHashUtil.parseHashOrNull(parts[2]) ?: return null
        val fileModifiedMs = parts[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val histogram = ColorHistogramUtil.parseHistogramOrNull(cached.histogram) ?: return null
        return ParsedImageHash(hash, histogram, fileModifiedMs)
    }

    private fun parseVideoHash(encoded: String): ParsedVideoHash? {
        val parts = encoded.split(':')
        if (parts.size != 7 || parts[0] != CACHE_VERSION || parts[1] != "v") return null
        val hashParts = parts[2].split(',')
        if (hashParts.size != VIDEO_FRAME_COUNT) return null
        val frameHashes = hashParts.map { PHashUtil.parseHashOrNull(it) ?: return null }
        val durationMs = parts[3].toLongOrNull()?.takeIf { it > 0 } ?: return null
        val aspectRatioMilli = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val quality = parts[5]
        if (quality.length != VIDEO_FRAME_COUNT || quality.any { it != '0' && it != '1' }) return null
        val fileModifiedMs = parts[6].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return ParsedVideoHash(
            frameHashes = frameHashes,
            informativeFrames = quality.map { it == '1' },
            durationMs = durationMs,
            aspectRatioMilli = aspectRatioMilli,
            fileModifiedMs = fileModifiedMs
        )
    }

    private fun encodeVideoHash(
        frameHashes: List<String>,
        informativeFrames: List<Boolean>,
        durationMs: Long,
        aspectRatioMilli: Int,
        fileModifiedMs: Long
    ): String {
        val quality = informativeFrames.joinToString("") { if (it) "1" else "0" }
        return "$CACHE_VERSION:v:${frameHashes.joinToString(",")}:$durationMs:$aspectRatioMilli:$quality:$fileModifiedMs"
    }

    private fun fileModifiedMs(mediaItem: MediaItem): Long {
        val file = File(mediaItem.id)
        return if (file.isFile) file.lastModified() else 0L
    }

    private data class HashingResult(val newHashes: List<PHashCache>, val skippedFilePaths: List<String>)

    private suspend fun processInParallel(
        items: List<MediaItem>,
        onProgress: (itemsProcessed: Int) -> Unit
    ): HashingResult = coroutineScope {
        if (items.isEmpty()) return@coroutineScope HashingResult(emptyList(), emptyList())

        val newHashes = mutableListOf<PHashCache>()
        val skippedPaths = mutableListOf<String>()

        val chunkSize = (Runtime.getRuntime().availableProcessors() * 2).coerceIn(1, 8)
        items.chunked(chunkSize).forEach { chunk ->
            ensureActive()
            val results = chunk.map { mediaItem ->
                async {
                    try {
                        val generated = generateHashes(mediaItem)
                        if (generated == null) {
                            null to mediaItem.id
                        } else {
                            val (pHash, histogram) = generated
                            PHashCache(mediaItem.id, mediaItem.dateModified, mediaItem.size, pHash, histogram) to null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Error while processing [redacted]. Skipping file. (${e.javaClass.simpleName})")
                        null to mediaItem.id
                    }
                }
            }.awaitAll()

            results.forEach { (hash, skippedPath) ->
                if (hash != null) newHashes.add(hash)
                if (skippedPath != null) skippedPaths.add(skippedPath)
            }
            onProgress(chunk.size)
        }

        HashingResult(newHashes, skippedPaths)
    }

    private suspend fun groupSimilarMedia(
        fullHashMap: Map<String, PHashCache>,
        mediaByPath: Map<String, MediaItem>,
        similarityLevel: SimilarityThresholdLevel,
        denialKeys: Set<String>
    ): List<SimilarGroup> = coroutineScope {
        val imageNodes = mutableListOf<ImageNode>()
        val videoNodes = mutableListOf<VideoNode>()
        for ((path, mediaItem) in mediaByPath) {
            val cached = fullHashMap[path] ?: continue
            if (mediaItem.isVideo) {
                parseVideoHash(cached.pHash)?.let { videoNodes.add(VideoNode(path, it)) }
            } else {
                parseImageHash(cached)?.let { imageNodes.add(ImageNode(path, it)) }
            }
        }
        imageNodes.sortBy { it.path }
        videoNodes.sortBy { it.path }

        val imageGroupsDeferred = async { groupImages(imageNodes, similarityLevel, denialKeys) }
        val videoGroupsDeferred = async { groupVideos(videoNodes, similarityLevel, denialKeys) }
        val grouped = imageGroupsDeferred.await() + videoGroupsDeferred.await()

        grouped.mapNotNull { (groupId, paths) ->
            val items = paths.mapNotNull { mediaByPath[it] }
            if (items.size > 1) {
                SimilarGroup(
                    pHash = groupId,
                    items = items.sortedBy { it.dateModified }
                )
            } else null
        }.sortedByDescending { it.items.sumOf { item -> item.size } }
    }

    /**
     * Banded candidate index (LSH-style) instead of prefix buckets.
     *
     * A 64-bit hash is split into four 16-bit bands. If two hashes are within
     * Hamming distance `threshold`, at least one band is within
     * `threshold / 4` (pigeonhole), so enumerating band values within that
     * radius finds every true candidate without comparing all pairs. Dense
     * buckets of identical/near-identical hashes are consumed by the first
     * centre that groups them, so they do not degenerate into O(n^2) scans.
     */
    private class BandIndex(hashesPerNode: List<List<ULong>>, private val radius: Int) {
        private val bands: Array<MutableMap<Int, MutableList<Int>>> =
            Array(BAND_COUNT) { mutableMapOf() }
        private val masks: List<Int> = masksUpToRadius(radius)

        init {
            hashesPerNode.forEachIndexed { nodeIndex, hashes ->
                val seen = mutableSetOf<Long>()
                for (hash in hashes) {
                    for (band in 0 until BAND_COUNT) {
                        val value = bandValue(hash, band)
                        if (seen.add((band.toLong() shl 32) or value.toLong())) {
                            bands[band].getOrPut(value) { mutableListOf() }.add(nodeIndex)
                        }
                    }
                }
            }
        }

        fun candidatesFor(hashes: List<ULong>): Set<Int> {
            val result = mutableSetOf<Int>()
            for (hash in hashes) {
                for (band in 0 until BAND_COUNT) {
                    val value = bandValue(hash, band)
                    for (mask in masks) {
                        bands[band][value xor mask]?.let { result.addAll(it) }
                    }
                }
            }
            return result
        }

        private fun bandValue(hash: ULong, band: Int): Int =
            ((hash shr (band * BAND_BITS)) and BAND_MASK).toInt()

        companion object {
            private const val BAND_COUNT = 4
            private const val BAND_BITS = 16
            private val BAND_MASK = 0xFFFFuL

            private fun masksUpToRadius(radius: Int): List<Int> {
                if (radius <= 0) return listOf(0)
                val masks = mutableListOf(0)
                fun choose(start: Int, remaining: Int, current: Int) {
                    if (remaining == 0) {
                        masks.add(current)
                        return
                    }
                    for (bit in start until BAND_BITS) {
                        choose(bit + 1, remaining - 1, current or (1 shl bit))
                    }
                }
                for (bits in 1..radius) choose(0, bits, 0)
                return masks
            }
        }
    }

    /** Unique, membership-derived group id: distinct groups can never merge. */
    private fun groupId(prefix: String, memberPaths: Set<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(memberPaths.sorted().joinToString("\n").toByteArray(Charsets.UTF_8))
        return prefix + digest.joinToString("") { "%02x".format(it) }
    }

    private fun isDeniedAgainstAny(path: String, groupPaths: Set<String>, denialKeys: Set<String>): Boolean =
        // Common case (no denials): skip pair-key string allocation entirely.
        denialKeys.isNotEmpty() &&
            groupPaths.any { member -> SimilarityDenial.createKey(path, member) in denialKeys }

    private suspend fun groupImages(
        nodes: List<ImageNode>,
        similarityLevel: SimilarityThresholdLevel,
        denialKeys: Set<String>
    ): List<Pair<String, Set<String>>> = coroutineScope {
        val pHashSimilarityThreshold = when (similarityLevel) {
            SimilarityThresholdLevel.STRICT -> 3
            SimilarityThresholdLevel.BALANCED -> 5
            SimilarityThresholdLevel.LOOSE -> 8
        }
        val colorHistogramDistanceThreshold = when (similarityLevel) {
            SimilarityThresholdLevel.STRICT -> 0.35
            SimilarityThresholdLevel.BALANCED -> 0.5
            SimilarityThresholdLevel.LOOSE -> 0.65
        }
        val pHashScreenshotThreshold = 2

        val index = BandIndex(nodes.map { listOf(it.parsed.hash) }, pHashSimilarityThreshold / 4)
        val visited = BooleanArray(nodes.size)
        val groups = mutableListOf<Pair<String, Set<String>>>()

        for (centerIndex in nodes.indices) {
            ensureActive()
            if (visited[centerIndex]) continue
            visited[centerIndex] = true
            val center = nodes[centerIndex]
            val currentGroup = mutableSetOf(center.path)

            val candidateIndices = index.candidatesFor(listOf(center.parsed.hash))
                .filter { it != centerIndex && !visited[it] }
                .sortedBy { nodes[it].path }
            for (candidateIndex in candidateIndices) {
                if (visited[candidateIndex]) continue
                val candidate = nodes[candidateIndex]
                if (isDeniedAgainstAny(candidate.path, currentGroup, denialKeys)) continue

                val threshold = if (isScreenshot(center.path) || isScreenshot(candidate.path)) {
                    pHashScreenshotThreshold
                } else {
                    pHashSimilarityThreshold
                }
                val distance = PHashUtil.hammingDistance(center.parsed.hash, candidate.parsed.hash)
                if (distance <= threshold &&
                    ColorHistogramUtil.areHistogramsSimilar(
                        center.parsed.histogram,
                        candidate.parsed.histogram,
                        colorHistogramDistanceThreshold
                    )
                ) {
                    currentGroup.add(candidate.path)
                    visited[candidateIndex] = true
                }
            }

            if (currentGroup.size > 1) {
                groups.add(groupId("img-v2-", currentGroup) to currentGroup.toSet())
            }
        }
        groups
    }

    private suspend fun groupVideos(
        nodes: List<VideoNode>,
        similarityLevel: SimilarityThresholdLevel,
        denialKeys: Set<String>
    ): List<Pair<String, Set<String>>> = coroutineScope {
        val videoPHashThreshold = when (similarityLevel) {
            SimilarityThresholdLevel.STRICT -> 2
            SimilarityThresholdLevel.BALANCED -> 4
            SimilarityThresholdLevel.LOOSE -> 7
        }

        val index = BandIndex(nodes.map { it.parsed.frameHashes }, videoPHashThreshold / 4)
        val visited = BooleanArray(nodes.size)
        val groups = mutableListOf<Pair<String, Set<String>>>()

        for (centerIndex in nodes.indices) {
            ensureActive()
            if (visited[centerIndex]) continue
            visited[centerIndex] = true
            val center = nodes[centerIndex]
            val currentGroup = mutableSetOf(center.path)

            val candidateIndices = index.candidatesFor(center.parsed.frameHashes)
                .filter { it != centerIndex && !visited[it] }
                .sortedBy { nodes[it].path }
            for (candidateIndex in candidateIndices) {
                if (visited[candidateIndex]) continue
                val candidate = nodes[candidateIndex]
                if (isDeniedAgainstAny(candidate.path, currentGroup, denialKeys)) continue
                if (areVideoHashesSimilar(center.parsed, candidate.parsed, videoPHashThreshold)) {
                    currentGroup.add(candidate.path)
                    visited[candidateIndex] = true
                }
            }

            if (currentGroup.size > 1) {
                groups.add(groupId("vid-v2-", currentGroup) to currentGroup.toSet())
            }
        }
        groups
    }

    /**
     * Robust video similarity: never one common frame. At least two
     * corresponding, informative frames (10%/50%/90%) must match within the
     * threshold, no informative corresponding frame may be wildly different,
     * and duration and aspect ratio must agree. Flat frames (black, logos,
     * fades) are marked uninformative at hash time and cannot establish a
     * match. Anything unknown fails closed.
     */
    private fun areVideoHashesSimilar(a: ParsedVideoHash, b: ParsedVideoHash, threshold: Int): Boolean {
        val durationTolerance = max(1_000L, min(a.durationMs, b.durationMs) / 10)
        if (abs(a.durationMs - b.durationMs) > durationTolerance) return false

        if (a.aspectRatioMilli <= 0 || b.aspectRatioMilli <= 0) return false
        val aspectTolerance = max(50, min(a.aspectRatioMilli, b.aspectRatioMilli) / 20)
        if (abs(a.aspectRatioMilli - b.aspectRatioMilli) > aspectTolerance) return false

        var informativePairs = 0
        var matchingPairs = 0
        for (position in 0 until VIDEO_FRAME_COUNT) {
            if (!a.informativeFrames[position] || !b.informativeFrames[position]) continue
            informativePairs++
            val distance = PHashUtil.hammingDistance(a.frameHashes[position], b.frameHashes[position])
            if (distance > threshold + 3) return false
            if (distance <= threshold) matchingPairs++
        }
        return informativePairs >= 2 && matchingPairs >= 2
    }

    private fun isScreenshot(filePath: String): Boolean {
        return filePath.contains("/screenshots", ignoreCase = true) ||
            filePath.substringAfterLast('/').startsWith("screen", ignoreCase = true)
    }

    private fun generateHashes(mediaItem: MediaItem): Pair<String, String?>? {
        return if (mediaItem.isVideo) {
            val frames = getVideoFrames(mediaItem) ?: return null
            try {
                if (frames.bitmaps.size != VIDEO_FRAME_COUNT) return null
                val frameHashes = frames.bitmaps.map { PHashUtil.calculateDHash(it) }
                if (frameHashes.any { !PHashUtil.isValidHash(it) }) return null
                val informative = frames.bitmaps.map {
                    PHashUtil.luminanceStdDev(it) >= MIN_INFORMATIVE_STDDEV
                }
                Pair(
                    encodeVideoHash(
                        frameHashes,
                        informative,
                        frames.durationMs,
                        frames.aspectRatioMilli,
                        fileModifiedMs(mediaItem)
                    ),
                    null
                )
            } finally {
                frames.bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        } else {
            val bitmap = getThumbnail(mediaItem, 256) ?: return null
            try {
                val pHash = PHashUtil.calculateDHash(bitmap)
                if (!PHashUtil.isValidHash(pHash)) return null
                val histogram = ColorHistogramUtil.generateHistogramString(bitmap)
                if (ColorHistogramUtil.parseHistogramOrNull(histogram) == null) return null
                Pair("$IMAGE_CACHE_PREFIX$pHash:${fileModifiedMs(mediaItem)}", histogram)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    private fun getThumbnail(mediaItem: MediaItem, size: Int): Bitmap? {
        return try {
            context.contentResolver.loadThumbnail(mediaItem.uri, Size(size, size), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Thumbnail generation failed for [redacted]. Message: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun getVideoFrames(mediaItem: MediaItem): VideoFrames? {
        val retriever = MediaMetadataRetriever()
        val frameList = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, mediaItem.uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durationMs <= 0) return null

            var width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: mediaItem.width
            var height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: mediaItem.height
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val swap = width
                width = height
                height = swap
            }
            val aspectRatioMilli = if (width > 0 && height > 0) width * 1000 / height else 0

            // Decode scaled frames only: full-resolution frames held in
            // parallel were an OOM path, and dHash needs 9x8 anyway.
            val targetSize = scaledFrameSize(width, height)
            val frameTimestampsUs = listOf(0.10, 0.50, 0.90).map { (durationMs * it).toLong() * 1000 }
            for (timeUs in frameTimestampsUs) {
                val frame = retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetSize.first,
                    targetSize.second
                ) ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?.let { fullFrame -> downscaleIfNeeded(fullFrame) }
                if (frame == null) {
                    frameList.forEach { if (!it.isRecycled) it.recycle() }
                    return null
                }
                frameList.add(frame)
            }
            return VideoFrames(frameList, durationMs, aspectRatioMilli)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Frame extraction failed for [redacted] (${e.javaClass.simpleName})")
            frameList.forEach { if (!it.isRecycled) it.recycle() }
            return null
        } finally {
            try {
                retriever.release()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error releasing MediaMetadataRetriever (${e.javaClass.simpleName})")
            }
        }
    }

    private fun scaledFrameSize(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return MAX_FRAME_DIMENSION to MAX_FRAME_DIMENSION
        val largest = max(width, height)
        if (largest <= MAX_FRAME_DIMENSION) return width to height
        val scale = MAX_FRAME_DIMENSION.toDouble() / largest
        return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
    }

    private fun downscaleIfNeeded(bitmap: Bitmap): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= MAX_FRAME_DIMENSION) return bitmap
        val target = scaledFrameSize(bitmap.width, bitmap.height)
        val scaled = bitmap.scale(target.first, target.second)
        if (scaled !== bitmap && !bitmap.isRecycled) bitmap.recycle()
        return scaled
    }

    private companion object {
        const val CACHE_VERSION = "v2"
        const val IMAGE_CACHE_PREFIX = "v2:i:"
        const val VIDEO_FRAME_COUNT = 3
        const val MAX_FRAME_DIMENSION = 256
        const val MIN_INFORMATIVE_STDDEV = 4.0
    }
}
