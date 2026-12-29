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

package com.cleansweep.ui.screens.session

import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.R
import com.cleansweep.data.repository.FolderSelectionMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.UnselectScanScope
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.model.FolderDetails
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthSession
import com.cleansweep.domain.session.MonthPendingCodec
import com.cleansweep.domain.session.MonthPendingPersist
import com.cleansweep.domain.session.MonthResumeCodec
import com.cleansweep.domain.session.MonthResumeStage
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.domain.session.MonthSessions
import com.cleansweep.domain.session.MonthSort
import com.cleansweep.domain.session.SessionMode
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.navigation.RESET_SEARCH_RESULT_KEY
import com.cleansweep.util.FileOperationsHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Comparator
import javax.inject.Inject

// Define folder sorting options
enum class FolderSortOption {
    ALPHABETICAL_ASC,
    ALPHABETICAL_DESC,
    SIZE_ASC,
    SIZE_DESC,
    ITEM_COUNT_ASC,
    ITEM_COUNT_DESC
}

// Define folder category
data class FolderCategory(
    val name: String,
    val folders: List<FolderDetails>
)

data class SessionSetupUiState(
    val isInitialLoad: Boolean = true,
    val showScanningMessage: Boolean = false,
    val allFolderDetails: List<FolderDetails> = emptyList(),
    val folderCategories: List<FolderCategory> = emptyList(),
    val selectedBuckets: List<String> = emptyList(),
    val isRefreshing: Boolean = false,
    val isSearching: Boolean = false, // New state for debounce race condition
    val error: String? = null,
    val currentSortOption: FolderSortOption = FolderSortOption.SIZE_DESC,
    val searchQuery: String = "",
    val favoriteFolders: Set<String> = emptySet(),
    val showFavoritesInSetup: Boolean = true,
    val recursivelySelectedRoots: Set<String> = emptySet(),
    val showRenameDialogForPath: String? = null,
    val toastMessage: String? = null,
    val showMoveFolderDialogForPath: String? = null,

    // Mark as Sorted Dialog State
    val showMarkAsSortedConfirmation: Boolean = false,
    val foldersToMarkAsSorted: List<FolderDetails> = emptyList(),

    // Contextual Selection Mode
    val isContextualSelectionMode: Boolean = false,
    val contextSelectedFolderPaths: Set<String> = emptySet(),
    val canFavoriteContextualSelection: Boolean = false,
    val sessionMode: SessionMode = SessionMode.MONTH,
    val monthSessions: List<MonthSession> = emptyList(),
    /** The library has month media at all, before filter/search: lets
     *  the empty state tell "nothing here" from "filtered out". */
    val hasMonthMedia: Boolean = false,
    val isLoadingMonths: Boolean = false,
    val monthSort: MonthSort = MonthSort.NEWEST_FIRST,
    val mediaTypeFilter: MediaTypeFilter = MediaTypeFilter.ALL,
    val monthSearchQuery: String = "",
    /** A month pending write failed and that month has not written
     *  successfully since (RR3): home toasts it on return, so a
     *  failed exit flush is never silent here. */
    val monthPersistFailed: Boolean = false,
    /** One-shot cold-start navigation into the active month session. */
    val autoResumeBucketIds: List<String>? = null
)

@HiltViewModel
class SessionSetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val fileOperationsHelper: FileOperationsHelper,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionSetupUiState())
    val uiState: StateFlow<SessionSetupUiState> = _uiState.asStateFlow()

    val searchAutofocusEnabled: StateFlow<Boolean> =
        preferencesRepository.searchAutofocusEnabledFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    private var hasInitializedSelection = false
    private val _isManualRefreshing = MutableStateFlow(false)


    companion object {
        private const val logTag ="SessionSetupViewModel"
        private const val MIN_REFRESH_DISPLAY_TIME_MS = 500L
        // Must mirror MAX_BUCKET_IDS in AppNavigation's swiper route:
        // beyond it createRoute throws, so refuse before any hand-off.
        private const val MAX_ROUTE_BUCKET_IDS = 256
        // Coalescing window for progress-driven regroups (R5).
        private const val MONTH_REGROUP_DEBOUNCE_MS = 500L
    }

    // Folder-mode data (filesystem scans, folder observer, selection
    // and favorites processing) is deferred until FOLDER is first
    // opened: in month mode none of it is on screen, and the scans
    // are two full storage walks competing with the month load.
    // Events arriving while deferred only set [folderDataDirty];
    // the first folder open (or the return to FOLDER after changes)
    // pays the load/refresh once. Selection/favorites therefore
    // initialise on first folder open instead of at startup: nothing
    // month-side reads them, and saveSelectedBucketsPreference()
    // refuses to overwrite the saved selection before that init.
    private var folderLoadStarted = false
    private var folderDataDirty = false

    init {
        // Month-first home: months load immediately at startup, not on
        // first tap of the Month chip. Folder data is deferred (see
        // ensureFolderDataLoaded), so startup pays no folder scan.
        loadMonthSessions()
        observeFolderUpdates()
        observeMonthProgress()
        observeMissingItems()
        observePersistFailures()
    }

    /** Per-month persist failures (RR3) mirrored for the home toast:
     *  any failed month counts here, and only that month's later
     *  successful write (or a global reset) clears it. */
    private fun observePersistFailures() {
        viewModelScope.launch {
            MonthPendingPersist.persistFailedMonths.collect { failed ->
                _uiState.update { it.copy(monthPersistFailed = failed.isNotEmpty()) }
            }
        }
    }

    /** First FOLDER open pays the folder load; later returns refresh
     *  only if folder-changing events landed while in month mode. */
    private fun ensureFolderDataLoaded() {
        if (!folderLoadStarted) {
            folderLoadStarted = true
            folderDataDirty = false
            initializeFolders()
        } else if (folderDataDirty) {
            folderDataDirty = false
            refreshFolders()
        }
    }

    private fun initializeFolders() {
        viewModelScope.launch {
            // Step 1: Check for cache existence to decide if we need to show the scanning message.
            val hasCache = mediaRepository.hasCache()
            if (!hasCache) {
                // If no cache, show the scanning message before the blocking scan call.
                _uiState.update { it.copy(showScanningMessage = true) }
            }

            // Step 2: Get initial folders. Fast if a cache exists, or it performs the initial scan.
            val initialFolders = mediaRepository.getInitialFolderDetails()

            // Step 3: Process the result and update the UI to its final loaded state.
            val processedState = processFolderDetails(
                foldersToProcess = initialFolders,
                favorites = preferencesRepository.sourceFavoriteFoldersFlow.first(),
                showFavorites = preferencesRepository.showFavoritesFirstInSetupFlow.first(),
                query = _uiState.value.searchQuery,
                sortOption = _uiState.value.currentSortOption
            )
            _uiState.update {
                it.copy(
                    isInitialLoad = false, // The initial load is now complete.
                    showScanningMessage = false, // Hide the message regardless of the outcome.
                    folderCategories = processedState.first,
                    favoriteFolders = processedState.second,
                    allFolderDetails = processedState.third
                )
            }

            if (initialFolders.isNotEmpty()) {
                Log.d(logTag, "Initialized ViewModel with ${initialFolders.size} folders.")
                if (hasCache) {
                    // If we started from a cache, trigger a non-blocking background check for external changes.
                    mediaRepository.checkForChangesAndInvalidate()
                }
            } else {
                Log.d(logTag, "Initialization complete. No media folders were found.")
            }

            // Step 4: Start observing folder flows for ongoing updates.
            // (Month/folder-event observers run from init: they only
            // set dirty flags while folder data is deferred.)
            observeAndProcessFolderDetails()
            observeRefreshStates()
        }
    }

    fun handleResetResult() {
        if (_uiState.value.searchQuery.isNotEmpty()) {
            Log.d(logTag, "Reset result received. Clearing search query.")
            updateSearchQuery("")
        }
        // Consume the result
        savedStateHandle[RESET_SEARCH_RESULT_KEY] = false
    }

    private fun observeRefreshStates() {
        viewModelScope.launch {
            combine(
                _isManualRefreshing,
                mediaRepository.isPerformingBackgroundRefresh
            ) { isManual, isBackground ->
                isManual || isBackground
            }.distinctUntilChanged().collect { isRefreshing ->
                _uiState.update { it.copy(isRefreshing = isRefreshing) }
            }
        }
    }

    private fun observeFolderUpdates() {
        viewModelScope.launch {
            folderUpdateEventBus.events.collect { event ->
                // Deltas are not applied incrementally (counts would drift
                // if any event is dropped): every folder change triggers
                // a guarded full refresh, so dropped/stale deltas can
                // never leave stale counts behind.
                // Files were applied/deleted/moved: the month cache
                // denominator is stale, so the next home refresh must
                // rescan MediaStore instead of regrouping from cache.
                allMediaCacheStale = true
                if (event is FolderUpdateEvent.FullRefreshRequired) {
                    hasInitializedSelection = false // Reset selection logic
                }
                if (_uiState.value.sessionMode == SessionMode.FOLDER && folderLoadStarted) {
                    Log.d(logTag, "Folder update event received. Triggering a manual refresh.")
                    refreshFolders()
                } else {
                    // Month mode (or folders never opened): no storage
                    // walk for data nobody is looking at. The return
                    // to FOLDER refreshes once (ensureFolderDataLoaded);
                    // the repository still applies count deltas to its
                    // DB cache in the meantime.
                    folderDataDirty = true
                }
            }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeAndProcessFolderDetails() {
        viewModelScope.launch {
            val dbFolderDetailsFlow = mediaRepository.observeMediaFoldersWithDetails()

            val favoritesFlow = preferencesRepository.sourceFavoriteFoldersFlow
            val showFavoritesFlow = preferencesRepository.showFavoritesFirstInSetupFlow
            val searchQueryFlow = _uiState.map { it.searchQuery }.distinctUntilChanged().debounce(200L)
            val sortOptionFlow = _uiState.map { it.currentSortOption }.distinctUntilChanged()

            combine(
                dbFolderDetailsFlow,
                favoritesFlow,
                showFavoritesFlow,
                searchQueryFlow,
                sortOptionFlow
            ) { foldersToProcess, favorites, showFavorites, query, sortOption ->

                if (_isManualRefreshing.value && foldersToProcess.isEmpty()) {
                    return@combine null // Skip emission during refresh wipe
                }
                processFolderDetails(foldersToProcess, favorites, showFavorites, query, sortOption)

            }.filterNotNull().catch { e ->
                Log.e(logTag, "Error in folder processing flow (${e.javaClass.simpleName})")
                val errorMessage = context.getString(R.string.failed_load_folders, e.message)
                _uiState.update { it.copy(error = errorMessage, isSearching = false) }
            }.collect { (newCategories, newFavorites, allFolders) ->
                _uiState.update { currentState ->
                    val allAvailableFolderPaths = allFolders.map { it.path }.toSet()

                    val sanitizedSelection = currentState.selectedBuckets.filter { it in allAvailableFolderPaths }

                    // We keep isInitialLoad as false because the main flow should not revert this.
                    currentState.copy(
                        folderCategories = newCategories,
                        favoriteFolders = newFavorites,
                        allFolderDetails = allFolders,
                        selectedBuckets = sanitizedSelection,
                        isSearching = false // Search is complete
                    )
                }

                if (!hasInitializedSelection && allFolders.isNotEmpty()) {
                    initializeSelection(allFolders)
                    hasInitializedSelection = true
                }
            }
        }
    }

    private fun processFolderDetails(
        foldersToProcess: List<FolderDetails>,
        favorites: Set<String>,
        showFavorites: Boolean,
        query: String,
        sortOption: FolderSortOption
    ): Triple<List<FolderCategory>, Set<String>, List<FolderDetails>> {
        val searchedFolders = if (query.isBlank()) {
            foldersToProcess
        } else {
            foldersToProcess.filter { it.name.contains(query, ignoreCase = true) }
        }

        val favoriteFolders = searchedFolders.filter { it.path in favorites }
        val nonFavoriteFolders = searchedFolders.filter { it.path !in favorites }
        val systemFolders = nonFavoriteFolders.filter { it.isSystemFolder }
        val userFolders = nonFavoriteFolders.filter { !it.isSystemFolder }

        val categories = listOfNotNull(
            if (showFavorites && favoriteFolders.isNotEmpty()) FolderCategory(context.getString(R.string.favorite_folders_category), favoriteFolders) else null,
            if (systemFolders.isNotEmpty()) FolderCategory(context.getString(R.string.system_folders_category), systemFolders) else null,
            if (userFolders.isNotEmpty()) FolderCategory(context.getString(R.string.user_folders_category), userFolders) else null
        )

        val sortedCategories = categories.map { category ->
            val primarySort: Comparator<FolderDetails> = if (category.name == context.getString(R.string.system_folders_category)) {
                compareByDescending { it.isPrimarySystemFolder }
            } else {
                compareBy { 0 }
            }

            val secondarySort: Comparator<FolderDetails> = when (sortOption) {
                FolderSortOption.ALPHABETICAL_ASC -> compareBy { it.name.lowercase() }
                FolderSortOption.ALPHABETICAL_DESC -> compareByDescending { it.name.lowercase() }
                FolderSortOption.SIZE_ASC -> compareBy { it.totalSize }
                FolderSortOption.SIZE_DESC -> compareByDescending { it.totalSize }
                FolderSortOption.ITEM_COUNT_ASC -> compareBy { it.itemCount }
                FolderSortOption.ITEM_COUNT_DESC -> compareByDescending { it.itemCount }
            }

            category.copy(folders = category.folders.sortedWith(primarySort.then(secondarySort)))
        }
        return Triple(sortedCategories, favorites, foldersToProcess)
    }

    private fun initializeSelection(allFolders: List<FolderDetails>) {
        viewModelScope.launch {
            val folderSelectionMode = preferencesRepository.folderSelectionModeFlow.first()
            val previouslySelectedBuckets = preferencesRepository.previouslySelectedBucketsFlow.first()
            val favoriteFolders = preferencesRepository.sourceFavoriteFoldersFlow.first()

            val allPaths = allFolders.map { it.path }.toSet()
            val baseSelection = when (folderSelectionMode) {
                FolderSelectionMode.ALL -> allPaths.toList()
                FolderSelectionMode.REMEMBER -> previouslySelectedBuckets.filter { it in allPaths }
                FolderSelectionMode.NONE -> emptyList()
            }
            val initialSelection = (baseSelection + favoriteFolders).distinct().filter { it in allPaths }

            _uiState.update { state ->
                state.copy(selectedBuckets = initialSelection)
            }
            Log.d(logTag, "Initial selection has been set with mode: $folderSelectionMode")
        }
    }


    private var allMediaCache: List<com.cleansweep.data.model.MediaItem> = emptyList()
    // Whether a folder-changing event (apply/delete/move) made the
    // cache stale. Invalidation is event-driven only, no blind TTL
    // rescan on every return home: a valid cache regroups in place.
    // Trade-off (staleness): edits made by other apps while CleanSweep
    // stays alive are not picked up until an in-app folder event, a
    // folder pull-to-refresh (which marks this cache stale), or a
    // process restart. The month denominator only changes on those
    // events in-app, so correctness of counts is unaffected.
    private var allMediaCacheStale: Boolean = true

    // Home visibility, reported by SessionSetupScreen's lifecycle:
    // regroups requested while the swiper/settings cover home only
    // set [monthRegroupDirty] and run once on return, instead of
    // regrouping the whole library behind the swiper on every pause.
    private var homeVisible = false
    private var monthRegroupDirty = false

    fun onHomeVisible() {
        homeVisible = true
        refreshMonthSessions()
        maybeAutoResumeMonthSession()
    }

    fun onHomeHidden() {
        homeVisible = false
    }

    fun setSessionMode(mode: SessionMode) {
        if (_uiState.value.sessionMode != mode) {
            MonthSessionStore.autoResumeConsumed = true
        }
        _uiState.update { it.copy(sessionMode = mode) }
        if (mode == SessionMode.MONTH) refreshMonthSessions()
        if (mode == SessionMode.FOLDER) {
            MonthSessionStore.clear()
            ensureFolderDataLoaded()
        }
    }

    // Filter/sort toggles are cheap views over the cached grouping
    // (MonthSessions.deriveView), never a full regroup.
    fun setMonthSort(sort: MonthSort) {
        if (_uiState.value.monthSort != sort) {
            MonthSessionStore.autoResumeConsumed = true
        }
        _uiState.update { it.copy(monthSort = sort) }; regroupMonths()
    }
    fun setMediaTypeFilter(filter: MediaTypeFilter) {
        if (_uiState.value.mediaTypeFilter != filter) {
            MonthSessionStore.autoResumeConsumed = true
        }
        _uiState.update { it.copy(mediaTypeFilter = filter) }; regroupMonths()
    }
    fun updateMonthSearchQuery(query: String) {
        if (_uiState.value.monthSearchQuery != query) {
            MonthSessionStore.autoResumeConsumed = true
        }
        _uiState.update { it.copy(monthSearchQuery = query) }
    }

    private var loadMonthsGeneration = 0
    private var loadMonthsQueued = false
    // A refresh requested while a load is in flight is queued, not
    // dropped: the in-flight scan may predate the event that made
    // the cache stale, and home would keep stale denominators with
    // no next trigger.
    private var refreshMonthsQueued = false
    private var hasCompletedFirstMonthLoad = false

    /**
     * Refreshes month counts/state, e.g. when returning from the
     * swiper. Cheap path first: regroup from the cached library,
     * which already reflects processed + pending decisions. A full
     * MediaStore rescan only happens when the cache is absent or
     * stale because files were applied/deleted/moved since the scan
     * (denominator changed); see [allMediaCacheStale] for the
     * external-edit staleness trade-off. A call while a scan is in
     * flight queues one follow-up pass instead of returning.
     */
    fun refreshMonthSessions() {
        if (_uiState.value.isLoadingMonths) {
            refreshMonthsQueued = true
            return
        }
        // Folder mode does not need month data: load once at startup,
        // refresh only when MONTH is shown again (setSessionMode).
        if (_uiState.value.sessionMode == SessionMode.FOLDER &&
            hasCompletedFirstMonthLoad
        ) return
        monthRegroupDirty = false
        if (hasCompletedFirstMonthLoad && !allMediaCacheStale) {
            regroupMonths()
        } else {
            loadMonthSessions()
        }
    }

    /**
     * Home month state follows processed + saved pending decisions.
     * Debounced/coalesced, and visibility-gated: while the swiper is
     * in the foreground each decision persists pending and would
     * otherwise regroup the whole library on every pause even though
     * home is not visible. Hidden changes only set the dirty flag;
     * returning home consumes it via [refreshMonthSessions].
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeMonthProgress() {
        viewModelScope.launch {
            combine(
                preferencesRepository.processedMediaPathsFlow,
                preferencesRepository.monthPendingFlow
            ) { processed, pending -> processed to pending }
                .distinctUntilChanged()
                .debounce(MONTH_REGROUP_DEBOUNCE_MS)
                .collect {
                    // Before the first month load there is no cache to
                    // regroup; that load reads the same flows itself.
                    if (hasCompletedFirstMonthLoad) regroupMonthsIfHomeMonthVisible()
                }
        }
    }

    /** Ghost items validated missing (see MonthSessionStore) leave
     *  the month denominators as soon as home can show it. */
    private fun observeMissingItems() {
        viewModelScope.launch {
            // StateFlow already conflates equal values.
            MonthSessionStore.missingItemIds.collect {
                if (hasCompletedFirstMonthLoad) regroupMonthsIfHomeMonthVisible()
            }
        }
    }

    private fun regroupMonthsIfHomeMonthVisible() {
        if (homeVisible && _uiState.value.sessionMode == SessionMode.MONTH) {
            regroupMonths()
        } else {
            monthRegroupDirty = true
        }
    }

    fun loadMonthSessions() {
        // Guard with queueing, not dropping: a reload requested while one
        // is in flight (e.g. re-entering MONTH after a session, so counts
        // refresh) runs right after, coalesced to a single extra pass.
        if (_uiState.value.isLoadingMonths) {
            loadMonthsQueued = true
            return
        }
        _uiState.update { it.copy(isLoadingMonths = true) }
        viewModelScope.launch {
            try {
                do {
                    loadMonthsQueued = false
                    val generation = ++loadMonthsGeneration
                    val staleAtStart = allMediaCacheStale
                    try {
                        val items = mediaRepository.getAllMediaItems()
                        if (generation == loadMonthsGeneration) {
                            // Ghost validation, bounded to the last
                            // month hand-off: items MediaStore still
                            // returns but that no longer exist on disk
                            // are marked missing before regrouping, so
                            // the denominator drops them instead of
                            // looping the month. Only ids still in the
                            // fresh scan are checked, so legitimately
                            // moved/deleted items are not marked.
                            validateHandOffMissing(items)
                            allMediaCache = items
                            reconcilePendingMonths(items)
                            // A folder event during the scan means files
                            // changed after it started: stay stale so the
                            // next refresh rescans instead of trusting
                            // a denominator that may already be wrong.
                            if (allMediaCacheStale == staleAtStart) {
                                allMediaCacheStale = false
                            }
                            hasCompletedFirstMonthLoad = true
                            regroupMonthsIfHomeMonthVisible()
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        Log.e(logTag, "Month sessions load failed (${e.javaClass.simpleName})")
                    }
                    // Queued refresh (requested mid-load): rescan only
                    // if an event made the cache stale meanwhile,
                    // otherwise one regroup after the load is enough.
                    if (refreshMonthsQueued && !loadMonthsQueued) {
                        refreshMonthsQueued = false
                        if (allMediaCacheStale) {
                            loadMonthsQueued = true
                        } else if (hasCompletedFirstMonthLoad) {
                            regroupMonthsIfHomeMonthVisible()
                        }
                    }
                } while (loadMonthsQueued)
            } finally {
                loadMonthsQueued = false
                refreshMonthsQueued = false
                _uiState.update { it.copy(isLoadingMonths = false) }
            }
        }
    }

    private suspend fun validateHandOffMissing(
        scannedItems: List<com.cleansweep.data.model.MediaItem>
    ) {
        // Candidates: the last hand-off plus everything already
        // marked missing, restricted to ids the fresh scan still
        // returns (legitimately moved/deleted items are absent from
        // the scan and are never marked). Validation is symmetric
        // (RR2): absent files are marked, files that exist again
        // (remounted card, restored copy) are un-marked, so nothing
        // stays excluded for the rest of the process once it is back.
        val scannedIds = scannedItems.mapTo(HashSet()) { it.id }
        val candidateIds = (MonthSessionStore.snapshot?.items.orEmpty().map { it.id } +
            MonthSessionStore.missingItemIds.value)
            .filter { it in scannedIds }
        if (candidateIds.isEmpty()) return
        val validation = withContext(Dispatchers.IO) {
            MonthSessionStore.validateMissing(
                candidateIds, candidateIds.toSet()
            ) { java.io.File(it).exists() }
        }
        if (validation.missingIds.isNotEmpty()) {
            Log.w(
                logTag,
                "Month hand-off has ${validation.missingIds.size} missing item(s); excluding them"
            )
            MonthSessionStore.markMissing(validation.missingIds)
        }
        if (validation.presentIds.isNotEmpty()) {
            MonthSessionStore.unmarkMissing(validation.presentIds)
        }
    }

    /**
     * Pending decisions saved under the old DATE_ADDED grouping move
     * to each item's capture-date month before home regroups/opens a
     * month, so they restore instead of being orphaned under the old
     * key. Skipped entirely when no pending is saved.
     */
    private suspend fun reconcilePendingMonths(
        items: List<com.cleansweep.data.model.MediaItem>
    ) {
        // Best-effort migration: a DataStore failure must not block the
        // month home after a successful scan. The failure is surfaced
        // through the shared persist-failed flag and retried next load.
        try {
            val pendingByMonth = preferencesRepository.monthPendingFlow.first()
            val resumeByKey = preferencesRepository.monthResumeFlow.first()
            if (pendingByMonth.isEmpty() && resumeByKey.isEmpty()) return
            val pendingIds = pendingByMonth.values.asSequence()
                .flatten()
                .mapNotNull { MonthPendingCodec.decode(it)?.itemId }
                .toSet() + resumeByKey.values.flatMap { state ->
                    listOfNotNull(
                        state.currentItemId,
                        state.nextItemId,
                        state.previousItemId
                    ) + state.skippedIds + state.excludedIds
                }
            if (pendingIds.isEmpty()) return
            // Only pending items need a month key: cost scales with the
            // pending count, not the whole library, on every load.
            val itemMonthKeys = withContext(Dispatchers.Default) {
                val zone = java.time.ZoneId.systemDefault()
                val now = System.currentTimeMillis()
                val keyByMonth = mutableMapOf<java.time.YearMonth?, String>()
                items.asSequence()
                    .filter { it.id in pendingIds }
                    .associate { item ->
                        val month = MonthSessions.monthOf(item, zone, now)
                        item.id to keyByMonth.getOrPut(month) {
                            MonthPendingCodec.pendingKey(
                                month, isUnknownDate = month == null
                            )!!
                        }
                    }
            }
            if (itemMonthKeys.isEmpty()) return
            // Coordinate with swiper flushes/clears: wait for in-flight
            // persists, then reconcile under the shared write lock. A
            // persist launched while the lock was held is joined and
            // reconciled in a second pass (bounded; the next load is
            // the backstop), so records cannot duplicate under old and
            // new keys or resurrect after a scoped clear.
            var settled = false
            repeat(3) {
                if (!settled) {
                    MonthPendingPersist.joinAll()
                    MonthPendingPersist.withWriteLock {
                        preferencesRepository.reconcileMonthPending(itemMonthKeys)
                    }
                    settled = !MonthPendingPersist.hasInFlight()
                }
            }
            MonthPendingPersist.markPersistSucceeded(
                MonthPendingPersist.GLOBAL_FAILURE_KEY
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MonthPendingPersist.markPersistFailed()
            Log.e(
                logTag,
                "Pending month reconcile failed (${e.javaClass.simpleName})"
            )
        }
    }

    private var regroupJob: kotlinx.coroutines.Job? = null
    @Volatile private var regroupGeneration = 0
    // Serialises regroups: the dedup fields and the base grouping
    // below are only read/written under this mutex, and the
    // generation is rechecked inside it before publishing, so a
    // slow stale regroup can never overwrite a newer list or the
    // dedup state (check-then-write race).
    private val regroupMutex = Mutex()
    // Inputs of the last completed regroup: regrouping again with the
    // same cache instance, filter, sort, reviewed, pending and
    // missing sets would produce the identical list — skip it.
    private var lastRegroupCache: List<com.cleansweep.data.model.MediaItem>? = null
    private var lastRegroupFilter: MediaTypeFilter? = null
    private var lastRegroupSort: MonthSort? = null
    private var lastRegroupReviewed: Set<String>? = null
    private var lastRegroupPendingIds: Set<String>? = null
    private var lastRegroupMissing: Set<String>? = null
    // Cached ALL/newest-first grouping for [lastBaseCache] minus
    // [lastBaseMissing]: progress/filter/sort changes derive views
    // from it (linear pass) instead of regrouping the library.
    private var lastBaseCache: List<com.cleansweep.data.model.MediaItem>? = null
    private var lastBaseMissing: Set<String>? = null
    private var lastBaseSessions: List<MonthSession> = emptyList()

    private fun regroupMonths() {
        val generation = ++regroupGeneration
        val cacheSnapshot = allMediaCache
        val stateSnapshot = _uiState.value
        regroupJob?.cancel()
        // Grouping/sorting a whole library is CPU work: keep it off the
        // main thread. State update is thread-safe via StateFlow.update.
        regroupJob = viewModelScope.launch(Dispatchers.Default) {
            val reviewed = preferencesRepository.processedMediaPathsFlow.first()
            val pendingIds = preferencesRepository.monthPendingFlow.first().values
                .flatten()
                .mapNotNull { MonthPendingCodec.decode(it)?.itemId }
                .toSet()
            val missing = MonthSessionStore.missingItemIds.value
            if (generation != regroupGeneration) return@launch
            regroupMutex.withLock {
                if (generation != regroupGeneration) return@withLock
                if (cacheSnapshot === lastRegroupCache &&
                    stateSnapshot.mediaTypeFilter == lastRegroupFilter &&
                    stateSnapshot.monthSort == lastRegroupSort &&
                    reviewed == lastRegroupReviewed &&
                    pendingIds == lastRegroupPendingIds &&
                    missing == lastRegroupMissing
                ) {
                    return@withLock
                }
                val base = if (cacheSnapshot === lastBaseCache && missing == lastBaseMissing) {
                    lastBaseSessions
                } else {
                    val visibleItems = if (missing.isEmpty()) cacheSnapshot
                    else cacheSnapshot.filterNot { it.id in missing }
                    MonthSessions.group(
                        visibleItems, MediaTypeFilter.ALL, MonthSort.NEWEST_FIRST,
                        reviewed, pendingIds
                    ).also {
                        lastBaseCache = cacheSnapshot
                        lastBaseMissing = missing
                        lastBaseSessions = it
                    }
                }
                val grouped = MonthSessions.deriveView(
                    base, stateSnapshot.mediaTypeFilter, stateSnapshot.monthSort,
                    reviewed, pendingIds
                )
                if (generation != regroupGeneration) return@withLock
                lastRegroupCache = cacheSnapshot
                lastRegroupFilter = stateSnapshot.mediaTypeFilter
                lastRegroupSort = stateSnapshot.monthSort
                lastRegroupReviewed = reviewed
                lastRegroupPendingIds = pendingIds
                lastRegroupMissing = missing
                monthRegroupDirty = false
                _uiState.update {
                    it.copy(monthSessions = grouped, hasMonthMedia = base.isNotEmpty())
                }
            }
            if (generation == regroupGeneration) {
                maybeAutoResumeMonthSession()
            }
        }
    }

    private var autoResumeCheckStarted = false

    /**
     * Cold-start/reboot auto-resume: if the app closed inside a month
     * session, reopen that exact month+filter once home data is
     * loaded. Manual month opening still restores the cursor even
     * when this does not run. Any failure stays home and consumes
     * the attempt for this process (no loop); the cursor itself is
     * kept for manual re-entry.
     */
    private fun maybeAutoResumeMonthSession() {
        if (MonthSessionStore.autoResumeConsumed || autoResumeCheckStarted) return
        if (!homeVisible || !hasCompletedFirstMonthLoad ||
            _uiState.value.isLoadingMonths
        ) return
        autoResumeCheckStarted = true
        viewModelScope.launch {
            try {
                // Decode/derive off the main thread; recheck the
                // guard after every suspension so a manual session
                // start or leaving home is never hijacked.
                val prepared = withContext(Dispatchers.Default) {
                    val resumeStates =
                        preferencesRepository.monthResumeFlow.first()
                    val active = MonthResumeCodec.activeState(resumeStates)
                        ?: return@withContext null
                    val base = lastBaseSessions.firstOrNull { session ->
                        MonthPendingCodec.pendingKey(
                            session.month, session.isUnknownDate
                        ) == active.monthKey
                    } ?: return@withContext null
                    val reviewed =
                        preferencesRepository.processedMediaPathsFlow.first()
                    val pendingIds = preferencesRepository.monthPendingFlow
                        .first().values.flatten()
                        .mapNotNull { MonthPendingCodec.decode(it)?.itemId }
                        .toSet()
                    val session = MonthSessions.deriveView(
                        listOf(base), active.filter, MonthSort.NEWEST_FIRST,
                        reviewed, pendingIds
                    ).firstOrNull() ?: return@withContext null
                    if (session.items.isEmpty()) return@withContext null
                    val scopeIds = session.items.mapTo(HashSet()) { it.id }
                    val hasPendingInScope = pendingIds.any { it in scopeIds }
                    val hasUndecided = session.items.any { item ->
                        item.id !in reviewed && item.id !in pendingIds &&
                            item.id !in active.skippedIds
                    }
                    Triple(active, session, hasPendingInScope to hasUndecided)
                }
                if (prepared == null) {
                    MonthSessionStore.autoResumeConsumed = true
                    return@launch
                }
                val (active, session, flags) = prepared
                val (hasPendingInScope, hasUndecided) = flags
                val scopeIds = session.items.mapTo(HashSet()) { it.id }
                if (active.stage == MonthResumeStage.COMPLETE &&
                    active.skippedIds.none { it in scopeIds } &&
                    !hasPendingInScope && !hasUndecided
                ) {
                    // Finished session: home Completed is enough.
                    MonthSessionStore.autoResumeConsumed = true
                    MonthPendingPersist.withWriteLock {
                        preferencesRepository.deactivateMonthResume(
                            active.monthKey, active.filter
                        )
                    }
                    return@launch
                }
                if (MonthSessionStore.autoResumeConsumed || !homeVisible) {
                    return@launch
                }
                val modeOrFilterChanged =
                    _uiState.value.sessionMode != SessionMode.MONTH ||
                        _uiState.value.mediaTypeFilter != active.filter
                _uiState.update {
                    it.copy(
                        sessionMode = SessionMode.MONTH,
                        mediaTypeFilter = active.filter
                    )
                }
                if (modeOrFilterChanged) regroupMonths()
                if (MonthSessionStore.autoResumeConsumed || !homeVisible) {
                    return@launch
                }
                val bucketIds = startMonthSession(session)
                MonthSessionStore.autoResumeConsumed = true
                if (bucketIds.isNotEmpty() && homeVisible) {
                    _uiState.update { it.copy(autoResumeBucketIds = bucketIds) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MonthSessionStore.autoResumeConsumed = true
                Log.e(logTag, "Auto-resume failed (${e.javaClass.simpleName})")
            }
        }
    }

    fun consumeAutoResumeNavigation() {
        _uiState.update { it.copy(autoResumeBucketIds = null) }
    }

    /**
     * Returns bucketIds for the existing swiper route; ordered items
     * and scope go via MonthSessionStore (idempotent hand-off, so a
     * double tap cannot churn the session token). Empty list =
     * refused, with a toast explaining why: a month spread over more
     * folders than the route cap, or with no resolvable folder, must
     * NOT set the store, or a later folder session would inherit a
     * hand-off that never navigated — and must not fail silently.
     */
    fun startMonthSession(session: MonthSession): List<String> {
        val bucketIds = session.bucketIds
        if (bucketIds.isEmpty() || bucketIds.size > MAX_ROUTE_BUCKET_IDS) {
            MonthSessionStore.clear()
            Log.w(logTag, "Month session refused: ${bucketIds.size} buckets")
            _uiState.update {
                it.copy(
                    toastMessage = if (bucketIds.isEmpty()) {
                        context.getString(R.string.month_session_unavailable)
                    } else {
                        context.getString(
                            R.string.too_many_folders_selected, MAX_ROUTE_BUCKET_IDS
                        )
                    }
                )
            }
            return emptyList()
        }
        MonthSessionStore.autoResumeConsumed = true
        MonthSessionStore.set(session)
        return bucketIds
    }

    /** Folder sessions must never inherit a stale month hand-off. */
    fun startFolderSession(bucketIds: List<String>): List<String> {
        MonthSessionStore.autoResumeConsumed = true
        MonthSessionStore.clear()
        // Folder session is the foreground session now: a month
        // cursor must not auto-resume over it on relaunch.
        val startedAt = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                MonthPendingPersist.withWriteLock {
                    preferencesRepository.deactivateAllMonthResume(startedAt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(logTag, "Deactivate month resume failed (${e.javaClass.simpleName})")
            }
        }
        return bucketIds
    }

    fun refreshFolders() {
        viewModelScope.launch {
            if (_isManualRefreshing.value) {
                Log.d(logTag, "Refresh: Manual refresh already in progress. Ignoring request.")
                return@launch
            }
            Log.d(logTag, "Refreshing folders...")
            folderDataDirty = false
            // A folder rescan is the manual "filesystem changed"
            // signal: the next month refresh rescans MediaStore too
            // instead of trusting the event-invalidated cache.
            allMediaCacheStale = true
            val startTime = System.currentTimeMillis()
            _isManualRefreshing.value = true
            try {
                mediaRepository.getMediaFoldersWithDetails(forceRefresh = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(logTag, "Error refreshing folders (${e.javaClass.simpleName})")
                val errorMessage = context.getString(R.string.failed_refresh_folders, e.message)
                _uiState.update {
                    it.copy(error = errorMessage)
                }
            } finally {
                withContext(NonCancellable) {
                    val elapsedTime = System.currentTimeMillis() - startTime
                    val remainingTime = MIN_REFRESH_DISPLAY_TIME_MS - elapsedTime
                    if (remainingTime > 0) {
                        Log.d(logTag, "Refresh finished in ${elapsedTime}ms. Delaying for ${remainingTime}ms.")
                        delay(remainingTime)
                    }
                    Log.d(logTag, "Refresh flow finished. Resetting isManualRefreshing flag.")
                    _isManualRefreshing.value = false
                }
            }
        }
    }

    fun changeSortOption(sortOption: FolderSortOption) {
        _uiState.update { it.copy(currentSortOption = sortOption) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query, isSearching = true) }
    }

    fun selectBucket(bucketId: String) {
        _uiState.update { state ->
            state.copy(
                selectedBuckets = (state.selectedBuckets + bucketId).distinct()
            )
        }
    }

    fun selectFolderRecursively(parentFolderPath: String) {
        _uiState.update { state ->
            val allChildPaths = state.allFolderDetails
                .filter { it.path.startsWith(parentFolderPath) }
                .map { it.path }
            val newSelection = (state.selectedBuckets + allChildPaths).distinct()
            val newRoots = state.recursivelySelectedRoots + parentFolderPath
            state.copy(selectedBuckets = newSelection, recursivelySelectedRoots = newRoots)
        }
    }

    fun deselectChildren(parentFolderPath: String) {
        _uiState.update { state ->
            val childPathsToDeselect = state.allFolderDetails
                .filter { it.path.startsWith(parentFolderPath) && it.path != parentFolderPath }
                .map { it.path }
                .toSet()

            val newSelection = state.selectedBuckets.toSet() - childPathsToDeselect
            val newRoots = state.recursivelySelectedRoots - parentFolderPath

            state.copy(
                selectedBuckets = newSelection.toList(),
                recursivelySelectedRoots = newRoots
            )
        }
    }

    fun unselectBucket(bucketId: String) {
        _uiState.update { state ->
            val currentSelection = state.selectedBuckets.toMutableSet()
            val currentRoots = state.recursivelySelectedRoots.toMutableSet()

            if (bucketId in currentRoots) {
                val allChildPaths = state.allFolderDetails
                    .filter { it.path.startsWith(bucketId) }
                    .map { it.path }
                currentSelection.removeAll(allChildPaths.toSet())
                currentRoots.remove(bucketId)
            } else {
                currentSelection.remove(bucketId)
            }

            state.copy(
                selectedBuckets = currentSelection.toList(),
                recursivelySelectedRoots = currentRoots
            )
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            val visiblePaths = state.folderCategories.flatMap { it.folders }.map { it.path }
            val newSelection = (state.selectedBuckets + visiblePaths).distinct()
            state.copy(selectedBuckets = newSelection)
        }
    }

    fun unselectAll() {
        viewModelScope.launch {
            val scope = preferencesRepository.unselectAllInSearchScopeFlow.first()
            _uiState.update { state ->
                val isSearching = state.searchQuery.isNotEmpty()

                if (isSearching && scope == UnselectScanScope.VISIBLE_ONLY) {
                    val visiblePaths = state.folderCategories.flatMap { it.folders }.map { it.path }.toSet()
                    val newSelection = state.selectedBuckets.filter { it !in visiblePaths }
                    state.copy(selectedBuckets = newSelection)
                } else {
                    state.copy(
                        selectedBuckets = emptyList(),
                        recursivelySelectedRoots = emptySet()
                    )
                }
            }
        }
    }

    fun saveSelectedBucketsPreference() {
        // Folder data is deferred until FOLDER is first opened, and
        // this is also called when starting a month session: never
        // overwrite the saved folder selection with the not-yet-
        // initialised (empty) one.
        if (!hasInitializedSelection) return
        viewModelScope.launch {
            val currentlySelected = _uiState.value.selectedBuckets
            preferencesRepository.savePreviouslySelectedBuckets(currentlySelected)
        }
    }

    fun toggleFavorite(folderId: String) {
        val folderInfo = _uiState.value.allFolderDetails.find { it.path == folderId }
        if (folderInfo?.isSystemFolder == true) {
            return
        }

        viewModelScope.launch {
            val currentFavorites = _uiState.value.favoriteFolders
            if (folderId in currentFavorites) {
                preferencesRepository.removeSourceFavoriteFolder(folderId)
            } else {
                preferencesRepository.addSourceFavoriteFolder(folderId)
            }
        }
    }

    fun showRenameDialog(path: String) {
        _uiState.update { it.copy(showRenameDialogForPath = path) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(showRenameDialogForPath = null) }
    }

    fun renameFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            fileOperationsHelper.renameFolder(oldPath, newName).onSuccess { newPath ->
                mediaRepository.handleFolderRename(oldPath, newPath)
                preferencesRepository.updateFolderPath(oldPath, newPath)
                _uiState.update { it.copy(
                    toastMessage = context.getString(R.string.folder_renamed),
                    showRenameDialogForPath = null
                )}
            }.onFailure { error ->
                _uiState.update { it.copy(
                    toastMessage = context.getString(R.string.error_prefix, error.message),
                    showRenameDialogForPath = null
                )}
            }
        }
    }

    fun markFolderAsSorted(folder: FolderDetails) {
        viewModelScope.launch {
            // Confirmation is mandatory: no dont-ask-again bypass.
            _uiState.update { it.copy(
                showMarkAsSortedConfirmation = true,
                foldersToMarkAsSorted = listOf(folder)
            ) }
        }
    }

    fun confirmMarkFolderAsSorted() {
        viewModelScope.launch {
            val folderPaths = _uiState.value.foldersToMarkAsSorted.map { it.path }.toSet()
            if (folderPaths.isEmpty()) return@launch

            performMarkFoldersAsSorted(folderPaths)
        }
    }

    private fun performMarkFoldersAsSorted(folderPathsToMark: Set<String>) {
        viewModelScope.launch {
            val currentState = _uiState.value
            val allFolderDetails = currentState.allFolderDetails
            val recursiveRootsInSelection = currentState.recursivelySelectedRoots.intersect(folderPathsToMark)

            val finalPathsToHide = folderPathsToMark.toMutableSet()

            if (recursiveRootsInSelection.isNotEmpty()) {
                recursiveRootsInSelection.forEach { rootPath ->
                    val childPaths = allFolderDetails
                        .filter { it.path.startsWith(rootPath) }
                        .map { it.path }
                    finalPathsToHide.addAll(childPaths)
                }
            }

            finalPathsToHide.forEach { preferencesRepository.addPermanentlySortedFolder(it) }
            mediaRepository.removeFoldersFromCache(finalPathsToHide)

            val message = context.resources.getQuantityString(
                R.plurals.folders_hidden_toast,
                folderPathsToMark.size,
                folderPathsToMark.size
            )

            _uiState.update {
                val updatedSelection = it.selectedBuckets.filterNot { path -> path in finalPathsToHide }
                it.copy(
                    selectedBuckets = updatedSelection,
                    toastMessage = message,
                    showMarkAsSortedConfirmation = false,
                    foldersToMarkAsSorted = emptyList()
                )
            }
        }
    }



    fun dismissMarkAsSortedDialog() {
        _uiState.update { it.copy(
            showMarkAsSortedConfirmation = false,
            foldersToMarkAsSorted = emptyList()
        ) }
    }

    fun showMoveFolderDialog(sourcePath: String) {
        _uiState.update { it.copy(showMoveFolderDialogForPath = sourcePath) }
        viewModelScope.launch {
            folderSearchManager.prepareForSearch(
                initialPath = null,
                coroutineScope = viewModelScope,
                excludedFolders = setOf(sourcePath)
            )
        }
    }

    fun dismissMoveFolderDialog() {
        _uiState.update { it.copy(showMoveFolderDialogForPath = null) }
        folderSearchManager.reset()
    }

    fun confirmMoveFolderSelection() {
        viewModelScope.launch {
            val sourcePath = _uiState.value.showMoveFolderDialogForPath ?: return@launch
            val destinationPath = folderSearchManager.state.value.browsePath ?: return@launch

            dismissMoveFolderDialog() // Hide dialog immediately

            val result = fileOperationsHelper.moveFolderContents(sourcePath, destinationPath)
            result.onSuccess { (movedCount, failedCount) ->
                mediaRepository.handleFolderMove(sourcePath, destinationPath)
                val baseMessage = context.resources.getQuantityString(R.plurals.moved_files_success_msg, movedCount, movedCount)
                val message = if (failedCount > 0) {
                    baseMessage + context.resources.getQuantityString(R.plurals.moved_files_failed_suffix, failedCount, failedCount)
                } else {
                    baseMessage
                }
                _uiState.update { it.copy(toastMessage = message) }
            }.onFailure { error ->
                _uiState.update { it.copy(toastMessage = context.getString(R.string.error_prefix, error.message)) }
            }
        }
    }

    // --- CONTEXTUAL SELECTION MODE ---

    private fun canFavoriteSelection(selectedPaths: Set<String>, allFolders: List<FolderDetails>): Boolean {
        return allFolders.any { it.path in selectedPaths && !it.isSystemFolder }
    }

    fun enterContextualSelectionMode(folderPath: String) {
        _uiState.update { state ->
            val initialSelection = if (folderPath in state.selectedBuckets) {
                state.selectedBuckets.toSet()
            } else {
                setOf(folderPath)
            }
            state.copy(
                isContextualSelectionMode = true,
                contextSelectedFolderPaths = initialSelection,
                canFavoriteContextualSelection = canFavoriteSelection(initialSelection, state.allFolderDetails)
            )
        }
    }

    fun exitContextualSelectionMode() {
        _uiState.update {
            it.copy(
                isContextualSelectionMode = false,
                contextSelectedFolderPaths = emptySet(),
                canFavoriteContextualSelection = false
            )
        }
    }

    fun toggleContextualSelection(folderPath: String) {
        _uiState.update { state ->
            val currentSelection = state.contextSelectedFolderPaths
            val newSelection = if (folderPath in currentSelection) {
                currentSelection - folderPath
            } else {
                currentSelection + folderPath
            }

            if (newSelection.isEmpty()) {
                state.copy(
                    isContextualSelectionMode = false,
                    contextSelectedFolderPaths = emptySet(),
                    canFavoriteContextualSelection = false
                )
            } else {
                state.copy(
                    contextSelectedFolderPaths = newSelection,
                    canFavoriteContextualSelection = canFavoriteSelection(newSelection, state.allFolderDetails)
                )
            }
        }
    }

    fun contextualSelectAll() {
        _uiState.update { state ->
            val allVisiblePaths = state.folderCategories.flatMap { it.folders }.map { it.path }.toSet()
            state.copy(
                contextSelectedFolderPaths = allVisiblePaths,
                canFavoriteContextualSelection = canFavoriteSelection(allVisiblePaths, state.allFolderDetails)
            )
        }
    }

    fun markSelectedFoldersAsSorted() {
        viewModelScope.launch {
            val selectedPaths = _uiState.value.contextSelectedFolderPaths
            val foldersToMark = _uiState.value.allFolderDetails
                .filter { it.path in selectedPaths }

            if (foldersToMark.isEmpty()) {
                exitContextualSelectionMode()
                return@launch
            }

            _uiState.update { it.copy(
                showMarkAsSortedConfirmation = true,
                foldersToMarkAsSorted = foldersToMark
            ) }
            exitContextualSelectionMode()
        }
    }

    fun toggleFavoriteForSelectedFolders() {
        viewModelScope.launch {
            val selectedPaths = _uiState.value.contextSelectedFolderPaths
            val currentFavorites = _uiState.value.favoriteFolders
            val allDetails = _uiState.value.allFolderDetails

            var favoritesAdded = 0
            var favoritesRemoved = 0

            selectedPaths.forEach { path ->
                val folder = allDetails.find { it.path == path }
                if (folder != null && !folder.isSystemFolder) {
                    if (path in currentFavorites) {
                        preferencesRepository.removeSourceFavoriteFolder(path)
                        favoritesRemoved++
                    } else {
                        preferencesRepository.addSourceFavoriteFolder(path)
                        favoritesAdded++
                    }
                }
            }

            val message = when {
                favoritesAdded > 0 && favoritesRemoved > 0 -> context.getString(R.string.favorites_added_removed_msg, favoritesAdded, favoritesRemoved)
                favoritesAdded > 0 -> context.resources.getQuantityString(R.plurals.favorites_added_msg, favoritesAdded, favoritesAdded)
                favoritesRemoved > 0 -> context.resources.getQuantityString(R.plurals.favorites_removed_msg, favoritesRemoved, favoritesRemoved)
                else -> context.getString(R.string.no_changes_system_folders)
            }
            _uiState.update { it.copy(toastMessage = message) }
            exitContextualSelectionMode()
        }
    }

    // --- END CONTEXTUAL SELECTION MODE ---


    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
