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

package com.cleansweep.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleService
import com.cleansweep.R
import com.cleansweep.data.repository.DuplicateScanScope
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.domain.model.DuplicateGroup
import com.cleansweep.domain.model.ScanResultGroup
import com.cleansweep.domain.model.SimilarGroup
import com.cleansweep.domain.repository.DuplicatesRepository
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.ScanScopeType
import com.cleansweep.domain.usecase.DuplicateFinderUseCase
import com.cleansweep.domain.usecase.SimilarFinderUseCase
import com.cleansweep.util.HiddenFileFilter
import com.cleansweep.ui.MainActivity
import com.cleansweep.ui.navigation.DUPLICATES_GRAPH_ROUTE
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeout
import java.io.File
import javax.inject.Inject

@AndroidEntryPoint
class DuplicateScanService : LifecycleService() {

    @Inject
    lateinit var stateHolder: DuplicateScanStateHolder
    @Inject
    lateinit var duplicateFinderUseCase: DuplicateFinderUseCase
    @Inject
    lateinit var similarFinderUseCase: SimilarFinderUseCase
    @Inject
    lateinit var duplicatesRepository: DuplicatesRepository
    @Inject
    lateinit var mediaRepository: MediaRepository
    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    private lateinit var notificationManager: NotificationManager
    private var scanJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // Generation bookkeeping. onStartCommand runs on the main thread
    // while job finally blocks run on IO, so every transition of
    // scanJob/scanGeneration/pendingStart is guarded by stateLock.
    private val stateLock = Any()
    private var scanGeneration: Long? = null
    private data class PendingStart(
        val scanForExact: Boolean,
        val scanForSimilar: Boolean,
        val generation: Long,
        val startId: Int
    )
    private var pendingStart: PendingStart? = null

    private data class ProgressTracker(
        val totalUnits: Int,
        var completedUnits: Int = 0,
        var currentPhase: String
    ) {
        fun add(units: Int) {
            completedUnits += units
        }
        fun getProgress(): Float {
            return if (totalUnits == 0) 1f else (completedUnits.toFloat() / totalUnits.toFloat()).coerceIn(0f, 1f)
        }
        fun setPhase(phase: String) {
            currentPhase = phase
        }
    }

    companion object {
        const val ACTION_START_SCAN = "com.cleansweep.ACTION_START_SCAN"
        const val ACTION_CANCEL_SCAN = "com.cleansweep.ACTION_CANCEL_SCAN"
        const val EXTRA_SCAN_EXACT = "com.cleansweep.EXTRA_SCAN_EXACT"
        const val EXTRA_SCAN_SIMILAR = "com.cleansweep.EXTRA_SCAN_SIMILAR"
        const val EXTRA_GENERATION = "com.cleansweep.EXTRA_GENERATION"
        private const val PROGRESS_CHANNEL_ID = "DUPLICATE_SCAN_CHANNEL"
        private const val RESULT_CHANNEL_ID = "DUPLICATE_RESULT_CHANNEL"
        private const val PROGRESS_NOTIFICATION_ID = 101
        private const val RESULT_NOTIFICATION_ID = 102

        private val DEEP_LINK_URI = "app://com.cleansweep/$DUPLICATES_GRAPH_ROUTE".toUri()

        // Define progress allocation for each phase
        private const val GATHERING_PROGRESS = 8
        private const val FILTERING_PROGRESS = 2
        private const val PREPARING_PROGRESS = 10
        private const val HASHING_PROGRESS = 80
        private const val BASE_PROGRESS_AFTER_PREPARE = GATHERING_PROGRESS + FILTERING_PROGRESS + PREPARING_PROGRESS

        // Hard bounds so a pathological library can never pin the CPU,
        // the wake lock, or the foreground service indefinitely. The scan
        // is read-only analysis: on timeout it reports an error and the
        // user can re-run it; nothing destructive ever happens here.
        private const val MAX_SCAN_TIMEOUT_MS = 30 * 60_000L
        // Wake lock must cover the whole scan timeout, otherwise a
        // long scan stalls with the screen off until it errors.
        private const val MAX_WAKE_LOCK_MS = MAX_SCAN_TIMEOUT_MS
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannels()
        Log.d("DuplicateScanService", "Service created.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_START_SCAN -> {
                // The generation travels in the Intent: the ViewModel
                // opened it with setScanning() before starting us.
                // Capturing "whatever generation is current now" (the
                // old behaviour) lost the scan entirely when a previous
                // job was still exiting: START was ignored as "already
                // running", the stale job's finally skipped teardown,
                // and the UI stayed in Scanning forever with no job.
                val generation = intent.getLongExtra(
                    EXTRA_GENERATION,
                    stateHolder.state.value.generation
                )
                // If the caller used startForegroundService() we MUST
                // call startForeground() promptly on every start, or
                // Android kills the app with
                // ForegroundServiceDidNotStartInTimeException.
                val initialPhase = getString(R.string.scanning_preparing_phase)
                if (!enterForeground(stateHolder.state.value.progressPhase ?: initialPhase, generation)) {
                    // Tag the error with this generation only: a failed
                    // foreground entry must never overwrite a newer scan.
                    stateHolder.setError(
                        "Could not start foreground scan service.",
                        generation = generation
                    )
                    teardownIfIdle(startId, generation)
                    return START_NOT_STICKY
                }
                val scanForExact = intent.getBooleanExtra(EXTRA_SCAN_EXACT, true)
                val scanForSimilar = intent.getBooleanExtra(EXTRA_SCAN_SIMILAR, true)
                var supersededJob: Job? = null
                var startNow = false
                var ignoreStale = false
                synchronized(stateLock) {
                    val active = scanJob?.isActive == true
                    when {
                        active && scanGeneration == generation -> {
                            Log.d("DuplicateScanService", "START_SCAN duplicate for generation $generation; already running.")
                        }
                        active && generation < (scanGeneration ?: Long.MIN_VALUE) -> {
                            ignoreStale = true
                        }
                        active -> {
                            // Newer generation while the old job is still
                            // exiting: cancel it and queue this start;
                            // the old job's finally launches the pending
                            // scan instead of tearing the service down.
                            pendingStart = PendingStart(scanForExact, scanForSimilar, generation, startId)
                            supersededJob = scanJob
                        }
                        generation < stateHolder.state.value.generation &&
                            stateHolder.state.value.scanState != BackgroundScanState.Scanning -> {
                            ignoreStale = true
                        }
                        else -> startNow = true
                    }
                }
                when {
                    startNow -> {
                        Log.d("DuplicateScanService", "Received START_SCAN gen=$generation exact=$scanForExact similar=$scanForSimilar")
                        startScan(scanForExact, scanForSimilar, startId, generation)
                    }
                    supersededJob != null -> {
                        Log.d("DuplicateScanService", "START_SCAN gen=$generation supersedes running scan; cancelling old job.")
                        supersededJob?.cancel(CancellationException("Superseded by newer scan"))
                    }
                    ignoreStale -> {
                        Log.d("DuplicateScanService", "START_SCAN gen=$generation ignored as stale.")
                        teardownIfIdle(startId, generation)
                    }
                }
            }
            ACTION_CANCEL_SCAN -> {
                Log.d("DuplicateScanService", "Received CANCEL_SCAN action.")
                // Cancellation only: background work never deletes or
                // moves files; destructive actions require explicit
                // in-app confirmation after results are shown.
                val generation = intent.getLongExtra(
                    EXTRA_GENERATION,
                    stateHolder.state.value.generation
                )
                val jobToCancel: Job?
                synchronized(stateLock) {
                    // A queued newer start is cancelled too.
                    if (pendingStart?.generation == generation) pendingStart = null
                    jobToCancel = if (scanGeneration == null || scanGeneration == generation) scanJob else null
                }
                if (jobToCancel?.isActive == true) {
                    jobToCancel.cancel(CancellationException("User initiated cancellation"))
                } else {
                    // No live job (already finished, or never started):
                    // publish Cancelled for this generation and tear
                    // down, instead of leaving the UI in Cancelling.
                    if (stateHolder.state.value.generation == generation &&
                        stateHolder.state.value.scanState == BackgroundScanState.Scanning
                    ) {
                        stateHolder.setCancelled(generation = generation)
                    }
                    // Stale cancel must not tear down a newer scan.
                    teardownIfIdle(startId, generation)
                }
            }
            else -> {
                // Null/unknown intent (e.g. system restart): nothing to do.
                teardownIfIdle(startId)
            }
        }

        return START_NOT_STICKY
    }

    /**
     * Atomic idle teardown: re-checks under [stateLock] that no job and
     * no queued start exist (and, when [generation] is given, that no
     * newer generation owns the service) before removing foreground /
     * wake lock / stopping. Previously the check and the teardown were
     * separate, so a stale cancel/teardown could strip foreground from
     * a scan that started in between. Returns true if torn down.
     */
    private fun teardownIfIdle(startId: Int, generation: Long? = null): Boolean =
        synchronized(stateLock) {
            val idle = scanJob?.isActive != true && pendingStart == null &&
                (generation == null || scanGeneration == null || scanGeneration == generation)
            if (idle) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                releaseWakeLock()
                stopSelf(startId)
            }
            idle
        }

    private fun enterForeground(phase: String, generation: Long): Boolean = try {
        startForeground(
            PROGRESS_NOTIFICATION_ID,
            createProgressNotification(0, phase, generation),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // e.g. ForegroundServiceStartNotAllowedException from background.
        Log.e("DuplicateScanService", "startForeground failed (${e.javaClass.simpleName})")
        false
    }

    // Android 15+ foreground-service time limit (dataSync). Stop cleanly
    // instead of being killed mid-scan with stale state.
    override fun onTimeout(startId: Int) {
        Log.w("DuplicateScanService", "Foreground service timeout (startId=$startId); cancelling scan.")
        val (generation, job) = synchronized(stateLock) {
            pendingStart = null
            scanGeneration to scanJob
        }
        if (generation != null) stateHolder.setCancelled(generation = generation)
        job?.cancel(CancellationException("Foreground service timeout"))
        teardownIfIdle(startId, generation)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onTimeout(startId)
    }

    private fun acquireWakeLock(timeout: Long) {
        if (wakeLock?.isHeld != true) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CleanSweep::DuplicateScanWakeLock"
            ).apply {
                acquire(timeout.coerceAtMost(MAX_WAKE_LOCK_MS))
            }
            Log.d("DuplicateScanService", "WakeLock acquired (capped at ${MAX_WAKE_LOCK_MS}ms).")
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
            wakeLock = null
            Log.d("DuplicateScanService", "WakeLock released.")
        }
    }

    private fun updateSharedProgress(tracker: ProgressTracker, generation: Long) {
        if (stateHolder.state.value.generation != generation) return
        val progress = tracker.getProgress()
        stateHolder.setProgress(progress, tracker.currentPhase, generation)
        notificationManager.notify(
            PROGRESS_NOTIFICATION_ID,
            createProgressNotification((progress * 100).toInt(), tracker.currentPhase, generation)
        )
    }

    private suspend fun validateAndFilterPaths(allPaths: List<String>): Pair<List<String>, ScanScopeType> {
        val scanScope = preferencesRepository.duplicateScanScopeFlow.first()
        if (scanScope == DuplicateScanScope.ALL_FILES) {
            return Pair(allPaths, ScanScopeType.FULL)
        }

        val listToValidate = if (scanScope == DuplicateScanScope.INCLUDE_LIST) {
            preferencesRepository.duplicateScanIncludeListFlow.first()
        } else {
            preferencesRepository.duplicateScanExcludeListFlow.first()
        }

        if (listToValidate.isEmpty()) {
            // Fail closed: an INCLUDE scope with no folders means "scan
            // nothing", never silently widen to a full-storage scan.
            // An empty EXCLUDE list legitimately means full scan.
            return if (scanScope == DuplicateScanScope.INCLUDE_LIST) {
                Pair(emptyList(), ScanScopeType.SCOPED)
            } else {
                Pair(allPaths, ScanScopeType.FULL)
            }
        }

        val validPaths = listToValidate.filter { File(it).exists() }.toSet()
        val removedCount = listToValidate.size - validPaths.size
        if (removedCount > 0) {
            Log.d("DuplicateScanService", "Removed $removedCount non-existent folders from scan scope settings.")
            if (scanScope == DuplicateScanScope.INCLUDE_LIST) {
                preferencesRepository.setDuplicateScanIncludeList(validPaths)
            } else {
                preferencesRepository.setDuplicateScanExcludeList(validPaths)
            }
            val plural = if (removedCount > 1) "s" else ""
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this, "Removed $removedCount non-existent folder$plural from scan scope settings.", Toast.LENGTH_LONG).show()
            }
        }

        if (validPaths.isEmpty()) {
            return if (scanScope == DuplicateScanScope.INCLUDE_LIST) {
                Pair(emptyList(), ScanScopeType.SCOPED)
            } else {
                Pair(allPaths, ScanScopeType.FULL)
            }
        }

        val filteredPaths = if (scanScope == DuplicateScanScope.INCLUDE_LIST) {
            allPaths.filter { path ->
                validPaths.any { includePath -> isPathWithin(path, includePath) }
            }
        } else { // EXCLUDE_LIST
            allPaths.filterNot { path ->
                validPaths.any { excludePath -> isPathWithin(path, excludePath) }
            }
        }
        return Pair(filteredPaths, ScanScopeType.SCOPED)
    }

    /** Segment-boundary containment: /DCIM/Camera must not match /DCIM/CameraBackup. */
    private fun isPathWithin(path: String, root: String): Boolean {
        val normalizedRoot = root.trimEnd('/')
        return path == normalizedRoot || path.startsWith("$normalizedRoot/")
    }

    private fun startScan(scanForExact: Boolean, scanForSimilar: Boolean, startId: Int, generation: Long) {
        Log.d("DuplicateScanService", "startScan invoked (gen=$generation).")
        // Every state write below is tagged with the generation the
        // ViewModel opened with setScanning() and sent in the Intent.
        // LAZY so scanJob/scanGeneration are registered before the job
        // can run (and finish): otherwise a fast job's finally would
        // not recognise itself as current and skip teardown.
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            val thisJob = currentCoroutineContext()[Job]
            val allUnreadableOrUnscannableFiles = mutableSetOf<String>()
            lateinit var scanScopeType: ScanScopeType

            // Resolve translated strings for phases
            val phasePreparing = getString(R.string.scanning_preparing_phase)
            val phaseExact = getString(R.string.scan_exact_duplicates_title)
            val phaseSimilar = getString(R.string.scan_similar_media_title)

            try {
              withTimeout(MAX_SCAN_TIMEOUT_MS) {
                // Quick check for immediate cancellation
                ensureActive()

                // The ViewModel is the source of truth for the initial phase, which we read from the state holder
                val tracker = ProgressTracker(100, 0, stateHolder.state.value.progressPhase ?: phasePreparing)
                updateSharedProgress(tracker, generation) // Immediately report the correct starting phase

                // --- Phase 1: Gathering & Filtering by Scope ---
                tracker.setPhase(phasePreparing)
                updateSharedProgress(tracker, generation)
                Log.d("DuplicateScanService", "Phase 1: Finding all media files.")
                val allFileSystemPaths = mediaRepository.getAllMediaFilePaths()
                val (scopedPaths, determinedScopeType) = validateAndFilterPaths(allFileSystemPaths.toList())
                scanScopeType = determinedScopeType
                Log.d("DuplicateScanService", "Scan scope is ${scanScopeType.name}. Paths after filtering: ${scopedPaths.size}/${allFileSystemPaths.size}")

                // Unreadable-file cache, scoped to this scan's paths only.
                val cachedUnreadable = duplicatesRepository.getUnreadableFileCache(scopedPaths)
                val cachedUnreadableMap = cachedUnreadable.associateBy { it.filePath }
                Log.d("DuplicateScanService", "Loaded ${cachedUnreadable.size} in-scope items from unreadable file cache.")


                // Calculate dynamic timeout and acquire wakelock based on scoped paths
                val videoExtensions = setOf(".mp4", ".mkv", ".webm", ".3gp", ".mov")
                val videoCount = scopedPaths.count { path ->
                    videoExtensions.any { ext -> path.endsWith(ext, ignoreCase = true) }
                }
                val imageCount = scopedPaths.size - videoCount
                // Heuristic: 2 min base + 150ms/image + 750ms/video
                val timeout = 120_000L + (imageCount * 150L) + (videoCount * 750L)
                acquireWakeLock(timeout)

                // Forceful cancellation check after blocking I/O
                if (!isActive) throw CancellationException("Cancelled after gathering file paths.")

                Log.d("DuplicateScanService", "Found ${scopedPaths.size} total files from file system within scope.")
                tracker.add(GATHERING_PROGRESS)
                updateSharedProgress(tracker, generation)

                // --- Phase 2: Pre-filtering ---
                tracker.setPhase(phasePreparing)
                updateSharedProgress(tracker, generation)
                val filesToProcess = scopedPaths
                    .filterNot { HiddenFileFilter.isPathExcludedFromScan(it) }
                    .map { File(it) }
                    .filter { file ->
                        val cached = cachedUnreadableMap[file.absolutePath]
                        if (cached != null && cached.lastModified == file.lastModified() && cached.size == file.length()) {
                            allUnreadableOrUnscannableFiles.add(file.absolutePath)
                            false // Exclude from processing
                        } else {
                            true // Include in processing
                        }
                    }
                // Forceful cancellation check after potentially long filter operation
                if (!isActive) throw CancellationException("Cancelled after filtering file paths.")

                Log.d("DuplicateScanService", "After hidden file and cache filters: ${filesToProcess.size} files to process.")
                tracker.add(FILTERING_PROGRESS)
                updateSharedProgress(tracker, generation)


                // --- Phase 3: Fetching All MediaItem objects ---
                tracker.setPhase(phasePreparing)
                updateSharedProgress(tracker, generation)
                val allMediaItems = mediaRepository.getMediaItemsFromPaths(filesToProcess.map { it.absolutePath })

                // Forceful cancellation check after blocking I/O
                if (!isActive) throw CancellationException("Cancelled after preparing media items.")

                Log.d("DuplicateScanService", "MediaItem conversion complete. Found ${allMediaItems.size} items.")
                tracker.add(PREPARING_PROGRESS)
                updateSharedProgress(tracker, generation)

                // Report files that couldn't be converted to MediaItems
                if (filesToProcess.size > allMediaItems.size) {
                    val convertedPaths = allMediaItems.map { it.id }.toSet()
                    val failedConversionPaths = filesToProcess.filter { it.absolutePath !in convertedPaths }.map { it.absolutePath }
                    allUnreadableOrUnscannableFiles.addAll(failedConversionPaths)
                    Log.w("DuplicateScanService", "${failedConversionPaths.size} files failed to be converted to MediaItems.")
                }

                // --- Hashing Progress Setup ---
                var totalHashingUnits = 0
                if (scanForExact) totalHashingUnits += allMediaItems.size
                if (scanForSimilar) totalHashingUnits += allMediaItems.size
                val hashingProgress = ProgressTracker(totalHashingUnits, 0, "")

                fun updateHashingProgress(processedUnits: Int) {
                    hashingProgress.add(processedUnits)
                    // Scale hashing progress to the remaining percentage of the bar
                    val hashingPercentage = (hashingProgress.getProgress() * HASHING_PROGRESS).toInt()
                    tracker.completedUnits = BASE_PROGRESS_AFTER_PREPARE + hashingPercentage
                    tracker.currentPhase = hashingProgress.currentPhase
                    updateSharedProgress(tracker, generation)
                }

                // --- Phase 4: Run Duplicate Finders ---
                var exactResults = listOf<DuplicateGroup>()
                if (scanForExact) {
                    hashingProgress.setPhase(phaseExact)
                    updateSharedProgress(tracker, generation) // Show the initial hashing phase name
                    Log.d("DuplicateScanService", "Executing exact duplicates scan.")
                    val exactScanResult = duplicateFinderUseCase.findDuplicates(
                        allMediaItems = allMediaItems,
                        onProgress = { itemsProcessed -> updateHashingProgress(itemsProcessed) }
                    )
                    exactResults = exactScanResult.groups
                    allUnreadableOrUnscannableFiles.addAll(exactScanResult.skippedFilePaths)
                    Log.d("DuplicateScanService", "Exact duplicates scan complete. Found ${exactResults.size} groups, skipped ${exactScanResult.skippedFilePaths.size} files.")
                }
                ensureActive()

                var similarResults = listOf<SimilarGroup>()
                if (scanForSimilar) {
                    hashingProgress.setPhase(phaseSimilar)
                    updateSharedProgress(tracker, generation) // Show the initial hashing phase name
                    Log.d("DuplicateScanService", "Executing similar media scan.")
                    // Exact-group members are excluded up front: they are
                    // never re-hashed for similarity and can never appear
                    // in both an exact and a similar group. When the exact
                    // phase did not run, exactResults is empty and nothing
                    // is excluded.
                    val exactPaths = exactResults
                        .flatMap { group -> group.items.map { it.id } }
                        .toSet()
                    val similarScanResult = similarFinderUseCase.findSimilar(
                        allMediaItems = allMediaItems,
                        onProgress = { itemsProcessed -> updateHashingProgress(itemsProcessed) },
                        pathsToExclude = exactPaths
                    )
                    similarResults = similarScanResult.groups
                    allUnreadableOrUnscannableFiles.addAll(similarScanResult.skippedFilePaths)
                    Log.d("DuplicateScanService", "Similar media scan complete. Found ${similarResults.size} groups, skipped ${similarScanResult.skippedFilePaths.size} files.")
                }
                ensureActive()

                // --- Phase 5: Combine and Finalize Results ---
                val exactResultFileSets = exactResults.map { it.items.map { item -> item.id }.toSet() }.toSet()
                val filteredSimilarResults = similarResults.filterNot { similarGroup ->
                    val similarSet = similarGroup.items.map { item -> item.id }.toSet()
                    similarSet in exactResultFileSets
                }

                val combinedResults = (exactResults + filteredSimilarResults)
                    .sortedWith(
                        compareBy<ScanResultGroup> { it !is DuplicateGroup }
                            .thenByDescending { it.items.sumOf { item -> item.size } }
                    )

                val hiddenGroupIds = duplicatesRepository.getHiddenGroupIds()
                val finalFilteredResults = if (hiddenGroupIds.isNotEmpty()) {
                    // We filter groups by compositionId to satisfy the requirement that a group
                    // only stays hidden if its exact membership remains unchanged.
                    combinedResults.filterNot { it.compositionId in hiddenGroupIds }
                } else {
                    combinedResults
                }

                Log.d("DuplicateScanService", "Scan complete. Final groups: ${finalFilteredResults.size}, Total unreadable/unscannable files: ${allUnreadableOrUnscannableFiles.size}")

                // Update the unreadable cache for next time
                if (allUnreadableOrUnscannableFiles.isNotEmpty()) {
                    val filesToCache = allUnreadableOrUnscannableFiles.mapNotNull {
                        try { File(it) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    }.filter { it.exists() }
                    duplicatesRepository.updateUnreadableFileCache(filesToCache)
                    Log.d("DuplicateScanService", "Updated unreadable file cache with ${filesToCache.size} items.")
                }

                val completionTimestamp = System.currentTimeMillis()

                // --- Persist FIRST, publish Complete only after the save
                // succeeds. Publishing Complete before saving let the UI
                // show (and act on) results that a process death or a DB
                // failure would silently lose.
                ensureActive()
                duplicatesRepository.saveScanResults(
                    groups = finalFilteredResults,
                    unscannableFiles = allUnreadableOrUnscannableFiles.toList(),
                    scopeType = scanScopeType,
                    timestamp = completionTimestamp
                )
                Log.d("DuplicateScanService", "Saved final scan results to the database with scope: ${scanScopeType.name}.")
                preferencesRepository.setHasRunDuplicateScanOnce()
                stateHolder.setComplete(
                    results = finalFilteredResults,
                    unscannableFiles = allUnreadableOrUnscannableFiles.toList(),
                    timestamp = completionTimestamp,
                    scanScopeType = scanScopeType,
                    generation = generation
                )
              } // withTimeout

            } catch (e: TimeoutCancellationException) {
                Log.w("DuplicateScanService", "Scan timed out after ${MAX_SCAN_TIMEOUT_MS}ms.")
                stateHolder.setError(
                    "Scan timed out. Try a narrower scan scope.",
                    generation = generation
                )
            } catch (e: CancellationException) {
                Log.d("DuplicateScanService", "Scan was cancelled. Reason: ${e.javaClass.simpleName}")
                stateHolder.setCancelled(generation = generation)
                throw e // never swallow cancellation
            } catch (e: Exception) {
                Log.e("DuplicateScanService", "Error during scan (${e.javaClass.simpleName})")
                stateHolder.setError("Error during scan: ${e.message}", generation = generation)
            } finally {
                // Decide teardown atomically: a queued newer start is
                // launched here (the superseded job must not tear the
                // service down under it); otherwise the foreground
                // state is always released so it can never be orphaned,
                // and the final notification is posted only when this
                // generation is still the current one.
                var pending: PendingStart? = null
                var isCurrentJob = false
                synchronized(stateLock) {
                    if (scanJob === thisJob) {
                        isCurrentJob = true
                        scanJob = null
                        scanGeneration = null
                        pending = pendingStart
                        pendingStart = null
                    }
                }
                val pendingToStart = pending
                if (isCurrentJob && pendingToStart != null &&
                    pendingToStart.generation == stateHolder.state.value.generation &&
                    stateHolder.state.value.scanState == BackgroundScanState.Scanning
                ) {
                    Log.d("DuplicateScanService", "Launching queued scan gen=${pendingToStart.generation}.")
                    startScan(
                        pendingToStart.scanForExact,
                        pendingToStart.scanForSimilar,
                        pendingToStart.startId,
                        pendingToStart.generation
                    )
                } else if (isCurrentJob) {
                    Log.d("DuplicateScanService", "Scan job finally block. Final state: ${stateHolder.state.value.scanState}.")
                    if (stateHolder.state.value.generation == generation) {
                        showFinalNotification(stateHolder.state.value)
                    }
                    // Atomic: if a newer scan/pending appeared since
                    // the lock was released, leave it untouched.
                    teardownIfIdle(startId, generation)
                } else {
                    Log.d("DuplicateScanService", "Stale scan job finished; leaving current scan untouched.")
                }
            }
        }
        synchronized(stateLock) {
            scanJob = job
            scanGeneration = generation
        }
        job.start()
    }

    private fun createProgressNotification(progress: Int, phase: String, generation: Long): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val cancelIntent = Intent(this, DuplicateScanService::class.java).apply {
            action = ACTION_CANCEL_SCAN
            // Generation-tagged: a stale notification's cancel can
            // never cancel a newer scan.
            putExtra(EXTRA_GENERATION, generation)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this, 1, cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, PROGRESS_CHANNEL_ID)
            .setContentTitle(getString(R.string.scanning_progress_title))
            .setContentText(phase)
            .setSmallIcon(R.drawable.ic_duplicates_scan)
            .setProgress(100, progress, false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(R.drawable.ic_cancel, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun showFinalNotification(finalState: DuplicateScanState) {
        val intent = Intent(Intent.ACTION_VIEW, DEEP_LINK_URI).apply {
            `package` = packageName
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notificationBuilder = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        when (finalState.scanState) {
            BackgroundScanState.Complete -> {
                val exactCount = finalState.results.count { it is DuplicateGroup }
                val similarCount = finalState.results.count { it is SimilarGroup }
                val skippedCount = finalState.unscannableFiles.size
                val summaryLines = mutableListOf<String>()

                if (exactCount > 0) summaryLines.add("Exact Duplicates: $exactCount groups")
                if (similarCount > 0) summaryLines.add("Similar Media: $similarCount groups")
                if (skippedCount > 0) summaryLines.add("Skipped: $skippedCount unreadable files")

                notificationBuilder
                    .setSmallIcon(R.drawable.ic_duplicates_scan)
                    .setContentTitle(getString(R.string.scan_complete_title))

                if (summaryLines.isEmpty()) {
                    notificationBuilder.setContentText("No duplicates found.")
                } else {
                    val inboxStyle = NotificationCompat.InboxStyle()
                        .setBigContentTitle(getString(R.string.scan_complete_title))
                    summaryLines.forEach { inboxStyle.addLine(it) }

                    if (finalState.unscannableFiles.isNotEmpty() && finalState.unscannableFiles.size <= 5) {
                        inboxStyle.addLine("") // separator
                        finalState.unscannableFiles.forEach { path ->
                            inboxStyle.addLine(File(path).name)
                        }
                    }
                    notificationBuilder.setContentText(summaryLines.joinToString(" • "))
                    notificationBuilder.setStyle(inboxStyle)
                }
            }
            BackgroundScanState.Cancelled -> {
                notificationBuilder
                    .setSmallIcon(R.drawable.ic_duplicates_scan)
                    .setContentTitle("Scan Cancelled")
                    .setContentText("The duplicate scan was cancelled.")
            }
            BackgroundScanState.Error -> {
                notificationBuilder
                    .setSmallIcon(R.drawable.ic_duplicates_scan)
                    .setContentTitle("Scan Failed")
                    .setContentText(finalState.errorMessage ?: "An unknown error occurred.")
            }
            else -> return
        }
        notificationManager.notify(RESULT_NOTIFICATION_ID, notificationBuilder.build())
    }

    private fun createNotificationChannels() {
        val progressChannel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            "Duplicate Scan Progress",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Shows the progress of the duplicate files scan."
            setSound(null, null)
        }
        val resultChannel = NotificationChannel(
            RESULT_CHANNEL_ID,
            "Duplicate Scan Results",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows the final result of the duplicate files scan."
        }
        notificationManager.createNotificationChannel(progressChannel)
        notificationManager.createNotificationChannel(resultChannel)
    }

    override fun onDestroy() {
        scanJob?.cancel(CancellationException("Service destroyed"))
        super.onDestroy()
        serviceJob.cancel()
        notificationManager.cancel(PROGRESS_NOTIFICATION_ID)
        releaseWakeLock()
        Log.d("DuplicateScanService", "Service destroyed, progress notification cancelled.")
    }
}
