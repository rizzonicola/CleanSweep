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

package com.cleansweep.ui.screens.duplicates

import android.content.Context
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.BuildConfig
import com.cleansweep.R
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.DuplicateScanScope
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.domain.bus.FileModificationEvent
import com.cleansweep.domain.bus.FileModificationEventBus
import com.cleansweep.domain.bus.FolderDelta
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.model.DuplicateGroup
import com.cleansweep.domain.model.ScanResultGroup
import com.cleansweep.domain.model.SimilarGroup
import com.cleansweep.domain.repository.DuplicatesRepository
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.PersistedScanResult
import com.cleansweep.domain.repository.ScanScopeType
import com.cleansweep.domain.usecase.DuplicateFinderUseCase
import com.cleansweep.util.HiddenFileFilter
import com.cleansweep.service.BackgroundScanState
import com.cleansweep.service.DuplicateScanService
import com.cleansweep.service.DuplicateScanStateHolder
import com.cleansweep.util.CoilPreloader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import javax.inject.Inject

data class StaleResultsInfo(
    val timestamp: Long,
    val scopeType: ScanScopeType,
    val isDismissed: Boolean = false
)

data class DuplicatesUiState(
    val scanState: ScanState = ScanState.Idle,
    val scanForExactDuplicates: Boolean = true,
    val scanForSimilarMedia: Boolean = true,
    val hasRunDuplicateScanOnce: Boolean = false,
    val canLoadFromCache: Boolean = false,
    val scanProgress: Float = 0f,
    val scanProgressPhase: String? = null,
    val resultGroups: List<ScanResultGroup> = emptyList(),
    val unscannableFiles: List<String> = emptyList(),
    val nonHiddenUnscannableFilesCount: Int = 0,
    val showUnscannableFilesDialog: Boolean = false,
    val showHiddenUnscannableFiles: Boolean = false,
    val showUnscannableSummaryCard: Boolean = true,
    val staleResultsInfo: StaleResultsInfo? = null,
    val selectedForDeletion: Set<String> = emptySet(),
    val spaceToReclaim: Long = 0L,
    val isDeleting: Boolean = false,
    val toastMessage: String? = null,
    val resultViewMode: ResultViewMode = ResultViewMode.LIST,
    val detailedGroup: ScanResultGroup? = null,
    val detailViewColumnCount: Int = 2,
    val gridViewColumnCount: Int = 2,
    val showConfirmDeleteAllExact: Boolean = true,
    // Scan Scope properties
    val scanScope: DuplicateScanScope = DuplicateScanScope.ALL_FILES,
    val includeList: Set<String> = emptySet(),
    val excludeList: Set<String> = emptySet()
)

enum class ScanState {
    Idle,
    Scanning,
    Cancelling,
    Complete
}

enum class ResultViewMode {
    LIST,
    GRID
}

@HiltViewModel
class DuplicatesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    private val duplicatesRepository: DuplicatesRepository,
    private val preferencesRepository: PreferencesRepository,
    private val stateHolder: DuplicateScanStateHolder,
    private val eventBus: FileModificationEventBus,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    private val coilPreloader: CoilPreloader,
    private val duplicateFinderUseCase: DuplicateFinderUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(DuplicatesUiState())
    val uiState: StateFlow<DuplicatesUiState> = _uiState.asStateFlow()

    private val logTag ="DuplicatesViewModel"
    // Cap copia open in cacheDir/shared e TTL pulizia.
    private val MAX_SHARED_COPY_BYTES = 1024L * 1024L * 1024L
    private val SHARED_COPY_TTL_MS = 24L * 60L * 60L * 1000L
    private var validatedCache: PersistedScanResult? = null

    /**
     * Physical identity of a media file, independent of the path alias it
     * was reached through: `/storage/emulated/0/DCIM/a.jpg` and
     * `/storage/self/primary/DCIM/a.jpg` are the SAME file, and treating
     * them as two copies let a "keeper" and a "target" be one file --
     * deleting the target deleted the keeper. Canonical path collapses
     * symlinked aliases; the file key (device+inode where available)
     * also collapses hard links. Cached per id for selection-time
     * guards; delete-time checks recompute fresh (see
     * [physicalIdentityFresh]) so a replaced file cannot inherit the
     * identity of the scanned one.
     */
    private val identityCache = mutableMapOf<String, String>()
    // Serializes selection ops now that keeper I/O runs on Dispatchers.IO.
    private val selectionMutex = Mutex()

    private fun physicalIdentity(id: String): String =
        identityCache.getOrPut(id) { physicalIdentityFresh(id) }

    private fun physicalIdentityFresh(id: String): String {
        val file = File(id)
        val canonical = try {
            file.canonicalPath
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            file.absolutePath
        }
        val fileKey = try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return if (fileKey != null) "key:$fileKey" else "path:$canonical"
    }

    /**
     * Keeper guard over ALL groups, by physical identity: returns the
     * selection with enough items spared that every group keeps at
     * least one unselected physical copy. An item can belong to several
     * groups (exact + similar, or overlapping similar groups), so
     * checking only the first containing group -- as toggleSelection
     * used to -- left the other groups deletable in full. Sparing
     * removes every selected alias of the spared physical file.
     */
    private fun enforceKeeperGuard(selection: Set<String>): Set<String> {
        if (selection.isEmpty()) return selection
        val groups = _uiState.value.resultGroups
        if (groups.isEmpty()) return selection
        var result = selection
        var changed = true
        while (changed) {
            changed = false
            val selectedIdentities = result.mapTo(mutableSetOf()) { physicalIdentity(it) }
            for (group in groups) {
                if (group.items.size < 2) continue
                val distinctIdentities = group.items.mapTo(mutableSetOf()) { physicalIdentity(it.id) }
                // Even a group whose items are all aliases of one
                // physical file must spare it: there is no second copy.
                if (distinctIdentities.isEmpty()) continue
                if (distinctIdentities.all { it in selectedIdentities }) {
                    val keeper = group.items
                        .sortedWith(compareBy<MediaItem> { it.dateAdded }.thenBy { it.id })
                        .first()
                    val keeperIdentity = physicalIdentity(keeper.id)
                    val spared = result.filter { physicalIdentity(it) == keeperIdentity }.toSet()
                    if (spared.isNotEmpty()) {
                        Log.w(logTag, "Sparing keeper from all-copies-selected selection: [redacted]")
                        result = result - spared
                        changed = true
                    }
                }
            }
        }
        return result
    }

    val displayedUnscannableFiles: StateFlow<List<String>> = uiState.map { state ->
        if (state.showHiddenUnscannableFiles) {
            state.unscannableFiles
        } else {
            state.unscannableFiles.filterNot { HiddenFileFilter.isUiHidden(it) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    init {
        // Synchronously initialize from the state holder to prevent flicker and restore state on re-entry
        val initialBackgroundState = stateHolder.state.value
        Log.d(logTag, "ViewModel init with background state: ${initialBackgroundState.scanState}")
        _uiState.update {
            when (initialBackgroundState.scanState) {
                // DO NOT handle Complete here, let the collector do it to prevent flicker on notification click
                BackgroundScanState.Complete -> it
                BackgroundScanState.Scanning -> {
                    it.copy(
                        scanState = ScanState.Scanning,
                        scanProgress = initialBackgroundState.progress,
                        scanProgressPhase = initialBackgroundState.progressPhase
                    )
                }
                else -> it
            }
        }

        viewModelScope.launch {
            preferencesRepository.hasRunDuplicateScanOnceFlow.collectLatest { hasRun ->
                _uiState.update { it.copy(hasRunDuplicateScanOnce = hasRun) }
            }
        }

        // Collect Scan Scope settings
        viewModelScope.launch {
            preferencesRepository.duplicateScanScopeFlow.collect { scope ->
                _uiState.update { it.copy(scanScope = scope) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.duplicateScanIncludeListFlow.collect { list ->
                _uiState.update { it.copy(includeList = list) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.duplicateScanExcludeListFlow.collect { list ->
                _uiState.update { it.copy(excludeList = list) }
            }
        }

        // Collect preference for confirm dialog
        viewModelScope.launch {
            preferencesRepository.showConfirmDeleteAllExactFlow.collectLatest { show ->
                _uiState.update { it.copy(showConfirmDeleteAllExact = show) }
            }
        }


        // One-time check for valid cache to show/hide the "Load" button
        viewModelScope.launch {
            if (duplicatesRepository.hasValidCachedResults()) {
                _uiState.update { it.copy(canLoadFromCache = true) }
            }
        }

        // If we re-entered during a background scan, we also need to load the results to show behind the progress bar.
        if (initialBackgroundState.scanState == BackgroundScanState.Scanning && initialBackgroundState.shouldShowResultsDuringScan) {
            viewModelScope.launch {
                restoreStaleResultsForBackgroundScan()
            }
        }


        // This collector is the source of truth for any SUBSEQUENT scan state changes.
        viewModelScope.launch {
            stateHolder.state.collectLatest { backgroundState ->
                Log.d(logTag, "Observed background state: ${backgroundState.scanState}")
                when (backgroundState.scanState) {
                    BackgroundScanState.Idle -> {
                        if (_uiState.value.scanState != ScanState.Complete) {
                            _uiState.update { it.copy(scanState = ScanState.Idle, scanProgress = 0f, scanProgressPhase = null) }
                        }
                    }
                    BackgroundScanState.Scanning -> {
                        _uiState.update {
                            it.copy(
                                scanState = ScanState.Scanning,
                                scanProgress = backgroundState.progress,
                                scanProgressPhase = backgroundState.progressPhase
                            )
                        }
                    }
                    BackgroundScanState.Complete -> {
                        val hadSelections = _uiState.value.selectedForDeletion.isNotEmpty()
                        val nonHiddenUnscannableCount = backgroundState.unscannableFiles.count { path -> !HiddenFileFilter.isPathExcludedFromScan(path) }

                        // Both timestamp and scopeType must be present for the state to be valid.
                        if (backgroundState.timestamp != null && backgroundState.scanScopeType != null) {
                            _uiState.update {
                                it.copy(
                                    scanState = ScanState.Complete,
                                    resultGroups = backgroundState.results,
                                    unscannableFiles = backgroundState.unscannableFiles,
                                    nonHiddenUnscannableFilesCount = nonHiddenUnscannableCount,
                                    showUnscannableSummaryCard = nonHiddenUnscannableCount > 0,
                                    scanProgress = 1f,
                                    scanProgressPhase = backgroundState.progressPhase,
                                    staleResultsInfo = StaleResultsInfo(
                                        timestamp = backgroundState.timestamp,
                                        scopeType = backgroundState.scanScopeType
                                    ),
                                    selectedForDeletion = emptySet(),
                                    spaceToReclaim = 0L,
                                    toastMessage = if (hadSelections) context.getString(R.string.scan_complete_selection_cleared) else null
                                )
                            }
                            // After a fresh *full* scan, clear any lingering scoped cache to avoid confusion.
                            if (backgroundState.scanScopeType == ScanScopeType.FULL) {
                                duplicatesRepository.clearScopedScanResults()
                            }
                            coilPreloader.preload(backgroundState.results.flatMap { it.items })
                        } else {
                            Log.e(logTag, "Scan complete but metadata is missing. Cannot update UI.")
                        }
                    }
                    BackgroundScanState.Cancelled -> {
                        _uiState.update { it.copy(toastMessage = context.getString(R.string.scan_cancelled_toast)) }
                        loadPersistedResults(isFallback = true)
                    }
                    BackgroundScanState.Error -> {
                        _uiState.update {
                            it.copy(
                                scanState = ScanState.Idle,
                                scanProgress = 0f,
                                scanProgressPhase = null,
                                toastMessage = backgroundState.errorMessage ?: context.getString(R.string.unknown_error)
                            )
                        }
                        loadPersistedResults(isFallback = true)
                    }
                }
            }
        }
    }

    fun loadPersistedResults(isFallback: Boolean) {
        viewModelScope.launch {
            val results = validatedCache ?: duplicatesRepository.loadLatestScanResults()
            if (results != null) {
                validatedCache = results
                val nonHiddenUnscannableCount = results.unscannableFiles.count { path -> !HiddenFileFilter.isPathExcludedFromScan(path) }
                _uiState.update {
                    it.copy(
                        scanState = ScanState.Complete,
                        resultGroups = results.groups,
                        unscannableFiles = results.unscannableFiles,
                        nonHiddenUnscannableFilesCount = nonHiddenUnscannableCount,
                        showUnscannableSummaryCard = nonHiddenUnscannableCount > 0,
                        scanProgress = if (isFallback) 0f else 1f,
                        scanProgressPhase = if (isFallback) null else "Complete",
                        staleResultsInfo = StaleResultsInfo(
                            timestamp = results.timestamp,
                            scopeType = results.scopeType
                        )
                    )
                }
                coilPreloader.preload(results.groups.flatMap { it.items })
            } else {
                _uiState.update {
                    it.copy(
                        scanState = ScanState.Idle,
                        scanProgress = 0f,
                        scanProgressPhase = null,
                        toastMessage = context.getString(R.string.no_valid_cache_toast)
                    )
                }
            }
        }
    }

    private fun restoreStaleResultsForBackgroundScan() {
        viewModelScope.launch {
            val results = validatedCache ?: duplicatesRepository.loadLatestScanResults()
            if (results != null) {
                validatedCache = results
                val nonHiddenUnscannableCount = results.unscannableFiles.count { path -> !HiddenFileFilter.isPathExcludedFromScan(path) }
                _uiState.update {
                    it.copy(
                        // Crucially, DO NOT change the scanState
                        resultGroups = results.groups,
                        unscannableFiles = results.unscannableFiles,
                        nonHiddenUnscannableFilesCount = nonHiddenUnscannableCount,
                        showUnscannableSummaryCard = nonHiddenUnscannableCount > 0,
                        staleResultsInfo = StaleResultsInfo(
                            timestamp = results.timestamp,
                            scopeType = results.scopeType
                        )
                    )
                }
            }
        }
    }

    fun resetToIdle() {
        _uiState.update {
            it.copy(
                scanState = ScanState.Idle,
                resultGroups = emptyList(),
                unscannableFiles = emptyList(),
                selectedForDeletion = emptySet(),
                spaceToReclaim = 0L,
                staleResultsInfo = null
            )
        }
    }

    fun toggleScanForExactDuplicates() {
        _uiState.update { it.copy(scanForExactDuplicates = !it.scanForExactDuplicates) }
    }

    fun toggleScanForSimilarMedia() {
        _uiState.update { it.copy(scanForSimilarMedia = !it.scanForSimilarMedia) }
    }

    fun toggleResultViewMode() {
        _uiState.update {
            val newMode = if (it.resultViewMode == ResultViewMode.LIST) ResultViewMode.GRID else ResultViewMode.LIST
            it.copy(resultViewMode = newMode)
        }
    }

    fun startScan() {
        if (_uiState.value.scanState == ScanState.Scanning || _uiState.value.scanState == ScanState.Cancelling) {
            _uiState.update { it.copy(toastMessage = context.getString(R.string.scan_already_in_progress)) }
            return
        }

        val currentState = _uiState.value
        if (!currentState.scanForExactDuplicates && !currentState.scanForSimilarMedia) {
            _uiState.update { it.copy(toastMessage = context.getString(R.string.select_one_scan_type)) }
            return
        }

        if (!currentState.hasRunDuplicateScanOnce) {
            viewModelScope.launch {
                preferencesRepository.setHasRunDuplicateScanOnce()
            }
        }

        val preparingStr = context.getString(R.string.scanning_preparing_phase)
        val shouldShowResultsDuringScan = currentState.resultGroups.isNotEmpty()
        val generation = stateHolder.setScanning(preparingStr, shouldShowResultsDuringScan)

        _uiState.update {
            it.copy(
                scanState = ScanState.Scanning,
                scanProgress = 0f,
                scanProgressPhase = preparingStr,
                // Only clear results if it's a fresh scan from idle
                resultGroups = if (shouldShowResultsDuringScan) it.resultGroups else emptyList(),
                unscannableFiles = if (shouldShowResultsDuringScan) it.unscannableFiles else emptyList(),
                // Selections should always be cleared for a new scan to avoid inconsistency
                selectedForDeletion = emptySet(),
                spaceToReclaim = 0L,
                detailedGroup = null,
                showUnscannableSummaryCard = if (shouldShowResultsDuringScan) it.nonHiddenUnscannableFilesCount > 0 else false
                // Do not hide stale info, let the UI logic handle it
            )
        }

        val intent = Intent(context, DuplicateScanService::class.java).apply {
            action = DuplicateScanService.ACTION_START_SCAN
            putExtra(DuplicateScanService.EXTRA_SCAN_EXACT, currentState.scanForExactDuplicates)
            putExtra(DuplicateScanService.EXTRA_SCAN_SIMILAR, currentState.scanForSimilarMedia)
            // The service validates this generation instead of capturing
            // whatever generation is current when it happens to run: a
            // START arriving while a previous job is still exiting must
            // supersede it, not be silently ignored (UI stuck Scanning).
            putExtra(DuplicateScanService.EXTRA_GENERATION, generation)
        }
        // The service calls startForeground() immediately on ACTION_START_SCAN.
        context.startForegroundService(intent)
        Log.d(
            logTag,
            "Start scan service command issued with exact=${currentState.scanForExactDuplicates}, similar=${currentState.scanForSimilarMedia}"
        )
    }

    fun cancelScan() {
        if (_uiState.value.scanState == ScanState.Scanning) {
            val cancellingStr = context.getString(R.string.scanning_cancelling_phase)
            _uiState.update {
                it.copy(
                    scanState = ScanState.Cancelling,
                    scanProgressPhase = cancellingStr
                )
            }
            val intent = Intent(context, DuplicateScanService::class.java).apply {
                action = DuplicateScanService.ACTION_CANCEL_SCAN
                putExtra(DuplicateScanService.EXTRA_GENERATION, stateHolder.state.value.generation)
            }
            context.startService(intent)
            Log.d(logTag, "Cancel scan service command issued.")
        } else {
            Log.w(logTag, "Cancel requested but not in a cancellable state. UI State: ${_uiState.value.scanState}")
        }
    }

    fun toggleSelection(item: MediaItem) {
        // Keeper identity does canonical/stat I/O: never on main thread.
        viewModelScope.launch(Dispatchers.IO) { selectionMutex.withLock { toggleSelectionIo(item) } }
    }

    private suspend fun toggleSelectionIo(item: MediaItem) {
        if (_uiState.value.isDeleting) return
        val currentState = _uiState.value
        val currentSelection = currentState.selectedForDeletion
        if (item.id !in currentSelection) {
            // Keeper guard over EVERY group containing this item (by id
            // or by physical alias), not just the first: selecting the
            // last unselected physical copy of any group is refused.
            // The keeper can be changed by deselecting another copy first.
            val itemIdentity = physicalIdentity(item.id)
            val selectedIdentities = currentSelection.mapTo(mutableSetOf()) { physicalIdentity(it) }
            val wouldOrphanGroup = currentState.resultGroups.any { group ->
                group.items.size > 1 &&
                    group.items.any { it.id == item.id || physicalIdentity(it.id) == itemIdentity } &&
                    group.items.none {
                        it.id !in currentSelection && physicalIdentity(it.id) != itemIdentity &&
                            physicalIdentity(it.id) !in selectedIdentities
                    }
            }
            if (wouldOrphanGroup) {
                Log.w(logTag, "Refusing to select last remaining copy of a duplicate group")
                return
            }
        }
        val newSelection = if (item.id in currentSelection) {
            currentSelection - item.id
        } else {
            currentSelection + item.id
        }
        updateSelection(newSelection)
    }

    fun selectAllButOldest(group: ScanResultGroup) {
        // Keeper identity does canonical/stat I/O: never on main thread.
        viewModelScope.launch(Dispatchers.IO) { selectionMutex.withLock { selectAllButOldestIo(group) } }
    }

    private suspend fun selectAllButOldestIo(group: ScanResultGroup) {
        val keeperIdentity = group.items.minByOrNull { it.dateAdded }?.let { physicalIdentity(it.id) }
        val idsToSelect = group.items.filter { physicalIdentity(it.id) != keeperIdentity }.map { it.id }.toSet()
        val idsToDeselect = group.items.map { it.id }.toSet()
        val currentSelection = _uiState.value.selectedForDeletion
        val newSelection = (currentSelection - idsToDeselect) + idsToSelect
        updateSelection(newSelection)
    }

    fun selectAllButNewest(group: ScanResultGroup) {
        // Keeper identity does canonical/stat I/O: never on main thread.
        viewModelScope.launch(Dispatchers.IO) { selectionMutex.withLock { selectAllButNewestIo(group) } }
    }

    private suspend fun selectAllButNewestIo(group: ScanResultGroup) {
        val keeperIdentity = group.items.maxByOrNull { it.dateAdded }?.let { physicalIdentity(it.id) }
        val idsToSelect = group.items.filter { physicalIdentity(it.id) != keeperIdentity }.map { it.id }.toSet()
        val idsToDeselect = group.items.map { it.id }.toSet()
        val currentSelection = _uiState.value.selectedForDeletion
        val newSelection = (currentSelection - idsToDeselect) + idsToSelect
        updateSelection(newSelection)
    }

    fun toggleSelectAllInGroup(group: ScanResultGroup) {
        // Keeper identity does canonical/stat I/O: never on main thread.
        viewModelScope.launch(Dispatchers.IO) { selectionMutex.withLock { toggleSelectAllInGroupIo(group) } }
    }

    private suspend fun toggleSelectAllInGroupIo(group: ScanResultGroup) {
        val groupIds = group.items.map { it.id }.toSet()
        val currentSelection = _uiState.value.selectedForDeletion
        val selectedInGroup = currentSelection.intersect(groupIds)

        // Keeper guard: "select all" selects all but the oldest copy, so at
        // least one keeper always survives. Toggling again (when every
        // non-keeper is already selected) clears the group selection.
        val keeperIdentity = group.items
            .sortedWith(compareBy<MediaItem> { it.dateAdded }.thenBy { it.id })
            .firstOrNull()?.let { physicalIdentity(it.id) }
        val selectableIds = group.items
            .filter { physicalIdentity(it.id) != keeperIdentity }
            .map { it.id }.toSet()
        val newSelection = if (selectableIds.isNotEmpty() && selectedInGroup.containsAll(selectableIds)) {
            currentSelection - groupIds
        } else {
            (currentSelection - groupIds) + selectableIds
        }
        updateSelection(newSelection)
    }

    private suspend fun updateSelection(rawSelection: Set<String>) = withContext(Dispatchers.IO) {
        val newSelection = enforceKeeperGuard(rawSelection)
        var reclaimableSpace = 0L
        val allItemsMap = _uiState.value.resultGroups.flatMap { it.items }.associateBy { it.id }

        val countedIdentities = mutableSetOf<String>()
        newSelection.forEach { id ->
            allItemsMap[id]?.let {
                if (countedIdentities.add(physicalIdentity(id))) {
                    reclaimableSpace += it.size
                }
            }
        }
        _uiState.update { it.copy(selectedForDeletion = newSelection, spaceToReclaim = reclaimableSpace) }
    }

    fun setShowConfirmDeleteAllExact(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowConfirmDeleteAllExact(enabled)
        }
    }

    fun deleteAllExactDuplicates() {
        if (_uiState.value.isDeleting) return
        val allIds = mutableSetOf<String>()
        val currentState = _uiState.value

        // Only process EXACT duplicates (DuplicateGroup), ignore SimilarGroup
        val exactGroups = currentState.resultGroups.filterIsInstance<DuplicateGroup>()

        if (exactGroups.isEmpty()) {
            _uiState.update { it.copy(toastMessage = context.getString(R.string.no_exact_duplicates_toast)) }
            return
        }

        exactGroups.forEach { group ->
            // Sort by date added (oldest first), then by ID for deterministic behavior
            val sorted = group.items.sortedWith(compareBy<MediaItem> { it.dateAdded }.thenBy { it.id })
            if (sorted.size > 1) {
                // Keep the first one (oldest), mark the rest for deletion
                val toDelete = sorted.drop(1).map { it.id }
                allIds.addAll(toDelete)
            }
        }

        if (allIds.isEmpty()) {
            _uiState.update { it.copy(toastMessage = context.getString(R.string.no_duplicates_to_delete_toast)) }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            selectionMutex.withLock { updateSelection(allIds) }
            // Trigger deletion logic (claim stays main-confined).
            withContext(Dispatchers.Main) { deleteSelectedFiles() }
        }
    }

    fun deleteSelectedFiles() {
        // Anti double-tap: a second delete while one is running would race
        // on the same selection/state.
        if (_uiState.value.isDeleting) return
        val currentState = _uiState.value
        // Claim synchronously (main-confined) so a rapid second tap
        // cannot slip in; keeper re-validation does canonical/stat
        // I/O and runs on Dispatchers.IO below.
        _uiState.update { it.copy(isDeleting = true) }
        viewModelScope.launch(Dispatchers.IO) {
          // Fresh identities: a replaced file must not inherit the
          // scanned file's identity.
          val itemsToProcess = selectionMutex.withLock {
              identityCache.clear()
              enforceKeeperGuard(currentState.selectedForDeletion)
          }
          if (itemsToProcess.isEmpty()) {
            _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.no_files_selected_delete)) }
            return@launch
          }
          try {
            val allItemsMap = currentState.resultGroups.flatMap { it.items }.associateBy { it.id }

            // Validate existence (a regular file, not just any node).
            val existingItemsToDelete = itemsToProcess.mapNotNull { id ->
                val item = allItemsMap[id]
                if (item != null && File(item.id).isFile) {
                    item
                } else {
                    Log.w(logTag, "File not found during deletion check: [redacted]")
                    null
                }
            }

            val nonExistentCount = itemsToProcess.size - existingItemsToDelete.size
            if (nonExistentCount > 0) {
                val message = context.resources.getQuantityString(
                    R.plurals.files_not_found_deleting_remaining,
                    nonExistentCount,
                    nonExistentCount
                )
                _uiState.update { it.copy(toastMessage = message) }
            }

            if (existingItemsToDelete.isEmpty()) {
                _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.no_files_found_on_disk)) }
                updateSelection(emptySet())
                return@launch
            }

            // Fresh physical identities for every decision below.
            val freshIdentity = mutableMapOf<String, String>()
            fun identityOf(id: String): String =
                freshIdentity.getOrPut(id) { physicalIdentityFresh(id) }
            val targetIdentities = existingItemsToDelete.mapTo(mutableSetOf()) { identityOf(it.id) }

            // Exact targets must be proven byte-identical to a surviving
            // keeper immediately before deletion, with fresh full hashes.
            // The keeper must be a different physical file from every
            // target (an alias of a target is not a keeper) and must
            // still exist. Items that also appear in a similar group
            // cannot bypass this check through the similar path.
            val existingById = existingItemsToDelete.associateBy { it.id }
            val exactGroups = currentState.resultGroups.filterIsInstance<DuplicateGroup>()
            val exactTargetIds = exactGroups
                .flatMap { it.items }
                .map { it.id }
                .filter { it in existingById }
                .toSet()
            val provenExactItems = mutableListOf<MediaItem>()
            exactGroups.forEach { group ->
                val targets = group.items.mapNotNull { existingById[it.id] }
                if (targets.isEmpty()) return@forEach
                val keeper = group.items
                    .filter {
                        it.id !in itemsToProcess &&
                            identityOf(it.id) !in targetIdentities &&
                            File(it.id).isFile
                    }
                    .sortedWith(compareBy<MediaItem> { it.dateAdded }.thenBy { it.id })
                    .firstOrNull()
                if (keeper == null) {
                    Log.w(logTag, "Exact delete skipped for ${targets.size} item(s): no surviving keeper")
                    return@forEach
                }
                provenExactItems += duplicateFinderUseCase.verifyExactDeletion(keeper, targets)
            }
            val provenExactIds = provenExactItems.map { it.id }.toSet()
            val unprovenExactItems = existingItemsToDelete.filter {
                it.id in exactTargetIds && it.id !in provenExactIds
            }
            if (unprovenExactItems.isNotEmpty()) {
                Log.w(
                    logTag,
                    "Exact delete skipped for ${unprovenExactItems.size} unproven item(s); keeping them selected"
                )
            }

            // Similar targets: re-verify at delete time that a keeper
            // still survives. The scan may be hours old; if the keeper
            // was deleted externally in the meantime, deleting every
            // remaining copy is exactly the loss this screen must not
            // cause. Keeper = unselected, physically distinct from all
            // targets, still a regular file of the scanned size (a
            // replaced/truncated file is not the scanned copy).
            val similarGroups = currentState.resultGroups.filterIsInstance<SimilarGroup>()
            val blockedSimilarIds = mutableSetOf<String>()
            similarGroups.forEach { group ->
                val targets = group.items.filter {
                    it.id in existingById && it.id !in exactTargetIds
                }
                if (targets.isEmpty()) return@forEach
                val keeperSurvives = group.items.any { candidate ->
                    candidate.id !in itemsToProcess &&
                        identityOf(candidate.id) !in targetIdentities &&
                        File(candidate.id).let { it.isFile && (candidate.size <= 0L || it.length() == candidate.size) }
                }
                if (!keeperSurvives) {
                    Log.w(
                        logTag,
                        "Similar delete skipped for ${targets.size} item(s): no surviving keeper"
                    )
                    blockedSimilarIds += targets.map { it.id }
                }
            }

            // One physical file is deleted once, however many aliases
            // were selected; alias ids are reported as deleted too so
            // no stale alias row survives in the results.
            val verifiedByIdentity = linkedMapOf<String, MediaItem>()
            existingItemsToDelete
                .filter {
                    (it.id !in exactTargetIds || it.id in provenExactIds) &&
                        it.id !in blockedSimilarIds
                }
                .forEach { verifiedByIdentity.putIfAbsent(identityOf(it.id), it) }
            val verifiedItemsToDelete = verifiedByIdentity.values.toList()
            val retainedItems = unprovenExactItems +
                existingItemsToDelete.filter { it.id in blockedSimilarIds }

            if (verifiedItemsToDelete.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        toastMessage = context.getString(R.string.could_not_delete_all)
                    )
                }
                updateSelection(retainedItems.map { it.id }.toSet())
                return@launch
            }

            val deletedIdentities = verifiedItemsToDelete.mapTo(mutableSetOf()) { identityOf(it.id) }
            val deletedAliasIds = currentState.resultGroups
                .flatMap { it.items }
                .filter { identityOf(it.id) in deletedIdentities }
                .map { it.id }
                .toSet()

            val success = mediaRepository.deleteMedia(verifiedItemsToDelete)
            onDeleteRequestCompleted(
                success = success,
                deletedItems = verifiedItemsToDelete,
                retainedSelectionIds = retainedItems.map { it.id }.toSet(),
                deletedAliasIds = deletedAliasIds
            )
          } catch (e: CancellationException) {
            _uiState.update { it.copy(isDeleting = false) }
            throw e
          } catch (e: Exception) {
            Log.e(logTag, "Delete failed (${e.javaClass.simpleName})")
            _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.could_not_delete_all)) }
          }
        }
    }

    private fun onDeleteRequestCompleted(
        success: Boolean,
        deletedItems: List<MediaItem>,
        retainedSelectionIds: Set<String> = emptySet(),
        deletedAliasIds: Set<String> = emptySet()
    ) {
        // Alias rows of a deleted physical file are gone too.
        val idsDeletedSuccessfully = deletedItems.map { it.id }.toSet() + deletedAliasIds
        viewModelScope.launch {
          try {
            if (success) {
                eventBus.postEvent(FileModificationEvent.FilesDeleted(idsDeletedSuccessfully.toList()))

                val folderDeltas = mutableMapOf<String, FolderDelta>()
                deletedItems.forEach { item ->
                    File(item.id).parent?.let { folderPath ->
                        val currentDelta = folderDeltas.getOrDefault(folderPath, FolderDelta(0, 0L))
                        folderDeltas[folderPath] = currentDelta.copy(
                            itemCountChange = currentDelta.itemCountChange - 1,
                            sizeChange = currentDelta.sizeChange - item.size
                        )
                    }
                }

                if (folderDeltas.isNotEmpty()) {
                    folderUpdateEventBus.post(FolderUpdateEvent.FolderBatchUpdate(folderDeltas))
                }

                val currentStaleInfo = _uiState.value.staleResultsInfo
                if (currentStaleInfo == null) {
                    Log.e(logTag, "Cannot update cache: stale info is missing.")
                    // Fallback or error handling
                    _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.unknown_error)) }
                    return@launch
                }

                val remainingGroups = _uiState.value.resultGroups.mapNotNull { group ->
                    val remainingItems = group.items.filterNot { it.id in idsDeletedSuccessfully }
                    if (remainingItems.size > 1) {
                        when (group) {
                            is DuplicateGroup -> group.copy(items = remainingItems)
                            is SimilarGroup -> group.copy(items = remainingItems)
                        }
                    } else {
                        null // Group no longer contains duplicates
                    }
                }

                // Preserve original timestamp and scope when saving modified cached results
                duplicatesRepository.saveScanResults(
                    groups = remainingGroups,
                    unscannableFiles = _uiState.value.unscannableFiles,
                    scopeType = currentStaleInfo.scopeType,
                    timestamp = currentStaleInfo.timestamp
                )

                val retainedIds = retainedSelectionIds.intersect(
                    remainingGroups.flatMap { it.items }.map { it.id }.toSet()
                )
                val retainedSpace = remainingGroups
                    .flatMap { it.items }
                    .filter { it.id in retainedIds }
                    .sumOf { it.size.coerceAtLeast(0L) }
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        toastMessage = if (retainedIds.isEmpty()) {
                            context.resources.getQuantityString(
                                R.plurals.files_deleted_success,
                                idsDeletedSuccessfully.size,
                                idsDeletedSuccessfully.size
                            )
                        } else {
                            // Some exact targets were not proven identical
                            // to a keeper and were deliberately kept.
                            context.getString(R.string.could_not_delete_all)
                        },
                        selectedForDeletion = retainedIds,
                        spaceToReclaim = retainedSpace,
                        resultGroups = remainingGroups,
                        detailedGroup = null,
                        canLoadFromCache = remainingGroups.isNotEmpty() // Update button state
                    )
                }
            } else {
                _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.could_not_delete_all)) }
            }
          } catch (e: CancellationException) {
            _uiState.update { it.copy(isDeleting = false) }
            throw e
          } catch (e: Exception) {
            // Files may already be deleted; never leave the UI stuck deleting.
            Log.e(logTag, "Post-delete update failed (${e.javaClass.simpleName})")
            _uiState.update { it.copy(isDeleting = false, toastMessage = context.getString(R.string.unknown_error)) }
          }
        }
    }

    private var openInProgress = false

    /**
     * Apre il file con URI sicuro, preparazione su Dispatchers.IO come
     * in Swiper: la query MediaStore e l'eventuale copia fino a 1 GiB
     * in `cacheDir/shared/` non devono mai girare sul main thread
     * (freeze/ANR su item non indicizzati grandi). URI MediaStore
     * `content://` se indicizzato, altrimenti copia cache-only con cap
     * e pulizia; mai fallback `file://`/URI originale.
     *
     * Sostituisce la storica `getOpenFileIntent` sincrona: i call site
     * in DuplicatesScreen devono chiamare `viewModel.openFile(item)`
     * invece di ottenere un Intent e lanciarlo loro.
     */
    fun openFile(item: MediaItem) {
        if (openInProgress) return
        openInProgress = true
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { preparaUriCondivisibile(item) }
                if (uri == null) {
                    Log.w(logTag, "Open not prepared: no safe URI")
                    Toast.makeText(
                        context,
                        context.getString(R.string.error_creating_uri),
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                val mimeType = context.contentResolver.getType(uri)
                    ?: item.mimeType.ifBlank { if (item.isVideo) "video/*" else "image/*" }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.no_app_to_open),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                openInProgress = false
            }
        }
    }

    private fun preparaUriCondivisibile(item: MediaItem): Uri? {
        if (item.uri.scheme == "content") return item.uri
        uriMediaStorePerPath(item.id)?.let { return it }

        val sorgente = File(item.id)
        if (!sorgente.isFile || Files.isSymbolicLink(sorgente.toPath())) return null
        val dimensione = sorgente.length()
        if (dimensione <= 0L || dimensione > MAX_SHARED_COPY_BYTES) return null

        val sharedDir = File(context.cacheDir, "shared")
        if (!sharedDir.exists() && !sharedDir.mkdirs()) return null
        pulisciSharedCache(sharedDir, dimensione)

        val nomeSicuro = item.displayName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(80)
            .ifBlank { "media" }
        val copia = File(sharedDir, "${UUID.randomUUID()}-$nomeSicuro")
        return try {
            var scritti = 0L
            sorgente.inputStream().use { input ->
                FileOutputStream(copia).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val letti = input.read(buffer)
                        if (letti < 0) break
                        scritti += letti
                        if (scritti > MAX_SHARED_COPY_BYTES) {
                            throw java.io.IOException("Shared copy exceeds cap")
                        }
                        output.write(buffer, 0, letti)
                    }
                    output.flush()
                    output.channel.force(true)
                }
            }
            if (scritti != dimensione) throw java.io.IOException("Shared copy size mismatch")
            FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.provider", copia)
        } catch (e: CancellationException) {
            copia.delete()
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Error preparing shared copy (${e.javaClass.simpleName})")
            copia.delete()
            null
        }
    }

    private fun uriMediaStorePerPath(path: String): Uri? = try {
        val queryUri = MediaStore.Files.getContentUri("external")
        context.contentResolver.query(
            queryUri,
            arrayOf(MediaStore.Files.FileColumns._ID),
            "${MediaStore.Files.FileColumns.DATA} = ?",
            arrayOf(path),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                ContentUris.withAppendedId(queryUri, cursor.getLong(0))
            } else {
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(logTag, "MediaStore lookup for open failed (${e.javaClass.simpleName})")
        null
    }

    /** Cancella copie >24h e, se serve spazio per la nuova, le piu' vecchie. */
    private fun pulisciSharedCache(sharedDir: File, byteInArrivo: Long) {
        val ora = System.currentTimeMillis()
        val copie = sharedDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
            ?: return
        var totale = 0L
        copie.forEach { copia ->
            if (ora - copia.lastModified() > SHARED_COPY_TTL_MS) {
                copia.delete()
            } else {
                totale += copia.length()
            }
        }
        val restanti = sharedDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }
            ?: return
        for (copia in restanti) {
            if (totale + byteInArrivo <= MAX_SHARED_COPY_BYTES) break
            totale -= copia.length()
            copia.delete()
        }
    }

    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun prepareForGroupDetailView(groupId: String) {
        val group = _uiState.value.resultGroups.find { it.uniqueId == groupId }
        _uiState.update { it.copy(detailedGroup = group) }
    }

    fun clearGroupDetailView() {
        _uiState.update { it.copy(detailedGroup = null) }
    }

    fun cycleDetailViewZoom() {
        _uiState.update {
            val newCount = when (it.detailViewColumnCount) {
                2 -> 3
                3 -> 1
                else -> 2
            }
            it.copy(detailViewColumnCount = newCount)
        }
    }

    fun setDetailViewColumnCount(newCount: Int) {
        _uiState.update {
            it.copy(detailViewColumnCount = newCount.coerceIn(1, 3))
        }
    }

    fun cycleGridViewZoom() {
        _uiState.update {
            val newCount = when (it.gridViewColumnCount) {
                2 -> 3
                3 -> 4
                4 -> 2
                else -> 2
            }
            it.copy(gridViewColumnCount = newCount)
        }
    }

    fun setGridViewColumnCount(newCount: Int) {
        _uiState.update {
            it.copy(gridViewColumnCount = newCount.coerceIn(2, 4))
        }
    }

    /**
     * Flags a group as "incorrect," recording a logical denial for all item pairs
     * within the group. This specifically corrects the similarity algorithm.
     */
    fun flagAsIncorrect(group: ScanResultGroup) {
        viewModelScope.launch {
            duplicatesRepository.addSimilarityDenials(group.items)
            _uiState.update {
                it.copy(
                    resultGroups = it.resultGroups.filterNot { g -> g.uniqueId == group.uniqueId },
                    toastMessage = context.getString(R.string.algorithm_corrected_toast)
                )
            }
        }
    }

    /**
     * Hides a specific group composition. If the group membership changes
     * (e.g., another duplicate is added), the group will reappear.
     */
    fun hideGroup(group: ScanResultGroup) {
        viewModelScope.launch {
            duplicatesRepository.hideGroupId(group.compositionId)
            _uiState.update {
                it.copy(
                    resultGroups = it.resultGroups.filterNot { g -> g.compositionId == group.compositionId },
                    toastMessage = context.getString(R.string.group_hidden_toast)
                )
            }
        }
    }

    fun showUnscannableFiles() {
        _uiState.update { it.copy(showUnscannableFilesDialog = true) }
    }

    fun hideUnscannableFiles() {
        _uiState.update { it.copy(showUnscannableFilesDialog = false) }
    }

    fun toggleShowHiddenUnscannableFiles() {
        _uiState.update { it.copy(showHiddenUnscannableFiles = !it.showHiddenUnscannableFiles) }
    }

    fun dismissUnscannableSummaryCard() {
        _uiState.update { it.copy(showUnscannableSummaryCard = false) }
    }

    fun dismissStaleResultsBanner() {
        _uiState.update {
            it.copy(staleResultsInfo = it.staleResultsInfo?.copy(isDismissed = true))
        }
    }
}
