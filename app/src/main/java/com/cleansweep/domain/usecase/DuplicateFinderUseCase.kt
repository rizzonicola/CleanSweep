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
import android.util.Log
import com.cleansweep.data.db.dao.FileSignatureDao
import com.cleansweep.data.db.entity.FileSignatureCache
import com.cleansweep.data.model.MediaItem
import com.cleansweep.domain.model.DuplicateGroup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

/**
 * Exact-duplicate finder.
 *
 * A group is "exact" only when every item has the same size AND the same
 * SHA-256 computed over the entire file content. Partial/sample hashes are
 * used solely as a pre-filter to decide which same-size candidates are worth
 * a full hash; they never define a group and never authorize a deletion.
 *
 * Fail-closed rules:
 * - a null, unreadable, truncated or size-mismatched stream yields no
 *   signature at all (the item is reported as skipped), never a placeholder;
 * - legacy weak signatures in the cache ("video-partial-*", "image-pixel-*")
 *   are never trusted: they are recomputed and overwritten with a versioned
 *   full-hash signature;
 * - [CancellationException] is always rethrown.
 */
class DuplicateFinderUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileSignatureDao: FileSignatureDao
) {
    private val TAG = "DuplicateFinderUseCase"

    data class DuplicateScanResult(
        val groups: List<DuplicateGroup>,
        val skippedFilePaths: List<String>
    )

    private data class SampledItem(val item: MediaItem, val sampleKey: String?)

    suspend fun findDuplicates(
        allMediaItems: List<MediaItem>,
        onProgress: (itemsProcessed: Int) -> Unit
    ): DuplicateScanResult = withContext(Dispatchers.IO) {
        if (allMediaItems.isEmpty()) {
            onProgress(0)
            return@withContext DuplicateScanResult(emptyList(), emptyList())
        }

        // Phase A: group by size. Singletons and empty files cannot be exact
        // duplicates of anything and cost no I/O.
        val potentialDuplicates = allMediaItems
            .filter { it.size > 0 }
            .groupBy { it.size }
            .values
            .filter { it.size > 1 }
            .flatten()
        val nonPotentialsCount = allMediaItems.size - potentialDuplicates.size
        if (nonPotentialsCount > 0) onProgress(nonPotentialsCount)

        if (potentialDuplicates.isEmpty()) {
            return@withContext DuplicateScanResult(emptyList(), emptyList())
        }

        // Scoped lookup only: rows outside this scan are neither loaded
        // nor purged by the invalid-row cleanup below.
        val cache = fileSignatureDao
            .getHashesByPaths(potentialDuplicates.map { it.id })
            .associateBy { it.filePath }
        val skippedPaths = mutableListOf<String>()
        val processed = AtomicInteger(0)
        val progressLock = Any()

        var lastReported = 0
        fun reportOneProcessed() {
            val done = processed.incrementAndGet()
            if (done % PROGRESS_BATCH == 0 || done == potentialDuplicates.size) {
                synchronized(progressLock) {
                    if (done > lastReported) {
                        onProgress(done - lastReported)
                        lastReported = done
                    }
                }
            }
        }

        // Phase B: sample pre-filter (head/center/tail). Items whose stream
        // cannot be sampled randomly are NOT skipped: they go straight to the
        // full-hash phase grouped by size alone, so correctness never depends
        // on seek support. A cached verified full hash also skips sampling.
        val cachedFullHashes = mutableMapOf<String, String>()
        val toSample = mutableListOf<MediaItem>()
        for (item in potentialDuplicates) {
            val cached = cache[item.id]
            val verified = cached?.let { parseVerifiedSignature(it, item) }
            if (verified != null) {
                cachedFullHashes[item.id] = verified
                reportOneProcessed()
            } else {
                toSample.add(item)
            }
        }

        val sampled: List<SampledItem> = coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_HASHES)
            toSample.map { item ->
                async {
                    semaphore.withPermit {
                        val sample = try {
                            sampleHash(item)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Sample hash failed for an item: ${e.javaClass.simpleName}")
                            null
                        }
                        reportOneProcessed()
                        SampledItem(item, sample)
                    }
                }
            }.awaitAll()
        }

        // Candidates for the full hash: sample collisions (same size + same
        // sample), unseekable items (same size), and items sharing size with
        // a cached full hash (their full hash decides, sample or not).
        val fullHashCandidates = mutableSetOf<MediaItem>()
        sampled
            .groupBy { it.item.size to it.sampleKey }
            .values
            .filter { group ->
                group.size > 1 || group.any { it.sampleKey == null }
            }
            .forEach { group -> group.forEach { fullHashCandidates.add(it.item) } }
        val sizesWithCachedHash = potentialDuplicates
            .filter { cachedFullHashes.containsKey(it.id) }
            .map { it.size }
            .toSet()
        sampled
            .filter { it.item.size in sizesWithCachedHash }
            .forEach { fullHashCandidates.add(it.item) }

        // Phase C: full SHA-256 streaming, bounded parallelism.
        val fullHashes = mutableMapOf<String, String>()
        fullHashes.putAll(cachedFullHashes)
        val hashesToUpsert = mutableListOf<FileSignatureCache>()
        coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_HASHES)
            fullHashCandidates.map { item ->
                async {
                    semaphore.withPermit {
                        val hash = try {
                            fullHash(item)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Full hash failed for an item: ${e.javaClass.simpleName}")
                            null
                        }
                        item to hash
                    }
                }
            }.awaitAll()
        }.forEach { (item, hash) ->
            if (hash != null) {
                fullHashes[item.id] = hash
                hashesToUpsert.add(
                    FileSignatureCache(
                        filePath = item.id,
                        lastModified = item.dateModified,
                        size = item.size,
                        hash = verifiedSignature(hash, item.size)
                    )
                )
            } else {
                skippedPaths.add(item.id)
            }
        }

        // Cache maintenance: persist verified signatures; delete legacy weak
        // or malformed rows so they can never be trusted again. Rows for
        // files outside this scan's scope are otherwise left alone.
        if (hashesToUpsert.isNotEmpty()) {
            fileSignatureDao.upsertHashes(hashesToUpsert)
        }
        // HashSet lookup: the previous `none {}` scan was O(invalid x upsert).
        val upsertedPaths = hashesToUpsert.mapTo(HashSet(hashesToUpsert.size)) { it.filePath }
        val invalidCachedPaths = cache.values
            .filter { parseVerifiedSignature(it, null) == null }
            .map { it.filePath }
            .filter { it !in upsertedPaths }
        invalidCachedPaths.chunked(CACHE_DELETE_CHUNK).forEach { chunk ->
            fileSignatureDao.deleteHashesByPath(chunk)
        }

        // Grouping key is (size, fullHash): groups can never mix sizes.
        val resultGroups = potentialDuplicates
            .filter { fullHashes.containsKey(it.id) }
            .groupBy { it.size to fullHashes.getValue(it.id) }
            .values
            .filter { it.size > 1 }
            .map { items ->
                DuplicateGroup(
                    signature = verifiedSignature(fullHashes.getValue(items.first().id), items.first().size),
                    items = items.sortedBy { it.dateModified },
                    sizePerFile = items.first().size
                )
            }
            .sortedByDescending { it.items.size * it.sizePerFile }

        Log.d(TAG, "Exact scan finished: ${resultGroups.size} groups, ${skippedPaths.size} skipped.")
        DuplicateScanResult(resultGroups, skippedPaths.distinct())
    }

    /**
     * Re-verifies, with fresh full hashes and no cache, which [targets] are
     * still byte-identical to [keeper] right now. Call this immediately
     * before deleting copies from an exact group.
     *
     * Returns only the targets proven identical to a keeper that itself was
     * successfully re-hashed. If the keeper is unreadable, changed size, or
     * is also present in [targets], returns an empty list: nothing may be
     * deleted on the strength of a stale scan. At least the keeper always
     * survives, so this can never authorize deleting every copy.
     */
    suspend fun verifyExactDeletion(
        keeper: MediaItem,
        targets: List<MediaItem>
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        // Dedup by PHYSICAL identity, not id: aliases/hard links of the
        // keeper are the keeper (never deletable targets), and aliases
        // of each other are one file, hashed/returned once.
        val keeperIdentity = physicalIdentity(keeper.id)
        val distinctTargets = targets
            .distinctBy { physicalIdentity(it.id) }
            .filter { physicalIdentity(it.id) != keeperIdentity }
        if (distinctTargets.isEmpty() || keeper.size <= 0) return@withContext emptyList()

        val keeperHash = try {
            fullHash(keeper)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return@withContext emptyList()

        coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_HASHES)
            distinctTargets.map { target ->
                async {
                    semaphore.withPermit {
                        if (target.size != keeper.size) {
                            null
                        } else {
                            val targetHash = try {
                                fullHash(target)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                null
                            }
                            if (targetHash != null && targetHash == keeperHash) target else null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /** fileKey (device+inode) collapses hard links; canonical path collapses aliases. IO: call off main. */
    private fun physicalIdentity(id: String): String {
        val file = File(id)
        val fileKey = try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()
        } catch (e: Exception) { null }
        if (fileKey != null) return "key:$fileKey"
        val canonical = try { file.canonicalPath } catch (e: Exception) { file.absolutePath }
        return "path:$canonical"
    }

    /**
     * SHA-256 over head/center/tail samples plus size and offsets.
     * Returns null when random access is unavailable or a sample cannot be
     * read in full; null means "unknown", never "equal".
     */
    private suspend fun sampleHash(item: MediaItem): String? {
        val pfd = context.contentResolver.openFileDescriptor(item.uri, "r") ?: return null
        return pfd.use { descriptor ->
            val channel = FileInputStream(descriptor.fileDescriptor).channel
            val md = MessageDigest.getInstance("SHA-256")
            md.update(item.size.toString().toByteArray(Charsets.UTF_8))
            val starts = listOf(
                0L,
                maxOf(0L, item.size / 2 - SAMPLE_BYTES / 2),
                maxOf(0L, item.size - SAMPLE_BYTES)
            )
            val buffer = ByteArray(BUFFER_BYTES)
            val byteBuffer = java.nio.ByteBuffer.wrap(buffer)
            for (start in starts) {
                coroutineContext.ensureActive()
                val wanted = minOf(SAMPLE_BYTES.toLong(), item.size - start).toInt()
                if (wanted <= 0) return null
                md.update(start.toString().toByteArray(Charsets.UTF_8))
                channel.position(start)
                var read = 0
                while (read < wanted) {
                    byteBuffer.clear()
                    byteBuffer.limit(minOf(buffer.size, wanted - read))
                    val n = channel.read(byteBuffer)
                    if (n <= 0) return null
                    md.update(buffer, 0, n)
                    read += n
                }
            }
            md.digest().toHexString()
        }
    }

    /**
     * SHA-256 over the entire stream. Returns null unless exactly
     * [MediaItem.size] bytes were read: a null, truncated, growing or
     * unreadable stream produces no signature.
     */
    private suspend fun fullHash(item: MediaItem): String? {
        val input = context.contentResolver.openInputStream(item.uri) ?: return null
        return input.use { stream ->
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0L
            while (true) {
                coroutineContext.ensureActive()
                val n = stream.read(buffer)
                if (n == -1) break
                if (n == 0) continue
                md.update(buffer, 0, n)
                total += n
                if (total > item.size) return null
            }
            if (total != item.size) null
            else md.digest().toHexString()
        }
    }

    private fun verifiedSignature(fullHashHex: String, size: Long): String =
        "$SIGNATURE_PREFIX$fullHashHex:$size"

    /**
     * Returns the full hash from a cache row only if it is a current-version
     * verified signature whose embedded size matches the row (and [item],
     * when given) and whose mtime/size still match [item]. Legacy weak
     * signatures ("video-partial-*", "image-pixel-*") return null.
     */
    private fun parseVerifiedSignature(row: FileSignatureCache, item: MediaItem?): String? {
        if (!row.hash.startsWith(SIGNATURE_PREFIX)) return null
        val rest = row.hash.removePrefix(SIGNATURE_PREFIX)
        val separator = rest.indexOf(':')
        if (separator < 0 || rest.indexOf(':', separator + 1) >= 0) return null
        val hex = rest.substring(0, separator)
        val sizeText = rest.substring(separator + 1)
        if (hex.length != 64 || !hex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        val embeddedSize = sizeText.toLongOrNull() ?: return null
        if (embeddedSize != row.size || embeddedSize <= 0) return null
        if (item != null && (row.size != item.size || row.lastModified != item.dateModified)) return null
        return hex
    }

    private fun ByteArray.toHexString(): String {
        val digits = "0123456789abcdef"
        val chars = CharArray(size * 2)
        forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xFF
            chars[index * 2] = digits[value ushr 4]
            chars[index * 2 + 1] = digits[value and 0x0F]
        }
        return String(chars)
    }

    private companion object {
        const val SIGNATURE_PREFIX = "exact:v2:sha256:"
        const val SAMPLE_BYTES = 64 * 1024
        const val BUFFER_BYTES = 256 * 1024
        const val MAX_PARALLEL_HASHES = 4
        const val PROGRESS_BATCH = 25
        const val CACHE_DELETE_CHUNK = 500
    }
}
