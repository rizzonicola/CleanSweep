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

package com.cleansweep.ui.screens.swiper

import android.content.Context
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.os.Parcelable
import android.util.Log
import android.widget.Toast
import androidx.compose.ui.unit.DpOffset
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.data.disposizione.ConfermaDefinitiva
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.Origine
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.SummaryViewMode
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.di.AppModule
import com.cleansweep.domain.bus.AppLifecycleEventBus
import com.cleansweep.domain.bus.FileModificationEvent
import com.cleansweep.domain.bus.FileModificationEventBus
import com.cleansweep.domain.bus.FolderDelta
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.util.CoilPreloader
import com.cleansweep.util.FileOperationsHelper
import com.cleansweep.util.ThumbnailPrewarmer
import com.cleansweep.widget.StorageInfoWidgetStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

sealed class NavigationEvent {
    data object NavigateUp : NavigationEvent()
}

sealed class FolderMenuState {
    data object Hidden : FolderMenuState()
    data class Visible(val folderPath: String, val pressOffset: DpOffset) : FolderMenuState()
}

@Parcelize
data class PendingChange(
    val item: MediaItem,
    val action: SwiperAction,
    val timestamp: Long = System.currentTimeMillis()
) : Parcelable

data class SwiperUiState(
    val isLoading: Boolean = true,
    val allMediaItems: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val currentItem: MediaItem? = null,
    val error: String? = null,
    val showAddTargetFolderDialog: Boolean = false,
    val showForgetMediaSearchDialog: Boolean = false,
    val showSuccessAnimation: Boolean = false,
    val targetFolders: List<Pair<String, String>> = emptyList(),
    val targetFavorites: Set<String> = emptySet(),
    val pendingChanges: List<PendingChange> = emptyList(),
    val showSummarySheet: Boolean = false,
    val compactFoldersView: Boolean = false,
    val hideFilename: Boolean = false,
    val summaryViewMode: SummaryViewMode = SummaryViewMode.LIST,
    val isApplyingChanges: Boolean = false,
    val toastMessage: String? = null,
    val defaultCreationPath: String = "",
    val folderIdToNameMap: Map<String, String> = emptyMap(),
    val isSortingComplete: Boolean = false,
    val isFolderBarExpanded: Boolean = false,
    val useLegacyFolderIcons: Boolean = false,
    val folderMenuState: FolderMenuState = FolderMenuState.Hidden,
    val showMediaItemMenu: Boolean = false,
    val mediaItemMenuOffset: DpOffset = DpOffset.Zero,
    val videoPlaybackPosition: Long = 0L,
    val videoPlaybackSpeed: Float = 1.0f,
    val isVideoMuted: Boolean = true,
    val showRenameDialogForPath: String? = null,
    val showConfirmExitDialog: Boolean = false,
    val currentTheme: AppTheme = AppTheme.SYSTEM,
    val isCurrentItemPendingConversion: Boolean = false,
    val isSkipButtonHidden: Boolean = true,
    val sessionSkippedMediaIds: Set<String> = emptySet(),
    val useFullScreenSummarySheet: Boolean = false,
    val fullScreenSwipe: Boolean = false,


    // Pre-processed lists for Summary Sheet performance
    val toDelete: List<PendingChange> = emptyList(),
    val toKeep: List<PendingChange> = emptyList(),
    val toConvert: List<PendingChange> = emptyList(),
    val groupedMoves: List<Pair<String, List<PendingChange>>> = emptyList()
)

// Helper for pre-processing summary lists to avoid code duplication
private data class SummaryLists(
    val toDelete: List<PendingChange>,
    val toKeep: List<PendingChange>,
    val toConvert: List<PendingChange>,
    val groupedMoves: List<Pair<String, List<PendingChange>>>
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SwiperViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val fileOperationsHelper: FileOperationsHelper,
    private val thumbnailPrewarmer: ThumbnailPrewarmer,
    private val coilPreloader: CoilPreloader,
    private val savedStateHandle: SavedStateHandle,
    val imageLoader: ImageLoader, // Standard image loader
    @AppModule.GifImageLoader val gifImageLoader: ImageLoader, // GIF-specific image loader
    private val eventBus: FileModificationEventBus,
    private val appLifecycleEventBus: AppLifecycleEventBus,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SwiperUiState())
    val uiState: StateFlow<SwiperUiState> = _uiState.asStateFlow()

    // Atomic anti double-tap guard for applyChanges (isApplyingChanges in UI
    // state alone races with coroutine scheduling).
    private val applyInProgress = AtomicBoolean(false)

    private val _navigationEvent = MutableSharedFlow<NavigationEvent>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val navigationEvent: SharedFlow<NavigationEvent> = _navigationEvent.asSharedFlow()

    private val newlyAddedTargetFolders = MutableStateFlow<Map<String, String>>(emptyMap())
    private val sessionHiddenTargetFolders = MutableStateFlow<Set<String>>(emptySet())

    val invertSwipe: StateFlow<Boolean> = preferencesRepository.invertSwipeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val swipeSensitivity: StateFlow<SwipeSensitivity> = preferencesRepository.swipeSensitivityFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SwipeSensitivity.MEDIUM)

    val swipeDownAction: StateFlow<SwipeDownAction> = preferencesRepository.swipeDownActionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SwipeDownAction.NONE)

    val rememberProcessedMedia: StateFlow<Boolean> = preferencesRepository.rememberProcessedMediaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val folderBarLayout: StateFlow<FolderBarLayout> =
        preferencesRepository.folderBarLayoutFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FolderBarLayout.HORIZONTAL)

    val folderNameLayout: StateFlow<FolderNameLayout> =
        preferencesRepository.folderNameLayoutFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FolderNameLayout.ABOVE)

    val skipPartialExpansion: StateFlow<Boolean> =
        preferencesRepository.skipPartialExpansionFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val addFolderFocusTarget: StateFlow<AddFolderFocusTarget> =
        preferencesRepository.addFolderFocusTargetFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AddFolderFocusTarget.SEARCH_PATH)

    val addFavoriteToTargetByDefault: StateFlow<Boolean> =
        preferencesRepository.addFavoriteToTargetByDefaultFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hintOnExistingFolderName: StateFlow<Boolean> =
        preferencesRepository.hintOnExistingFolderNameFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val screenshotDeletesVideo: StateFlow<Boolean> =
        preferencesRepository.screenshotDeletesVideoFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val screenshotJpegQuality: StateFlow<String> =
        preferencesRepository.screenshotJpegQualityFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "90")


    private var bucketIds: List<String> = emptyList()
    private var initializeJob: kotlinx.coroutines.Job? = null
    private var _invertSwipe = false
    private var processedMediaIds = emptySet<String>()
    private var sessionProcessedMediaIds = mutableSetOf<String>()
    private var _rememberProcessedMediaEnabled = true
    private var _defaultVideoSpeed = 1.0f
    private var lastUsedTargetPath: String? = null
    private val unindexedFileCounter = AtomicInteger(0)
    private val _dialogSearchQuery = MutableStateFlow("")

    companion object {
        private const val logTag ="SwiperViewModel_DEBUG"
        private const val jitlogTag ="SwiperViewModel_JIT"
        // Cap copia share/open in cacheDir/shared e TTL pulizia.
        private const val MAX_SHARED_COPY_BYTES = 1024L * 1024L * 1024L
        private const val SHARED_COPY_TTL_MS = 24L * 60L * 60L * 1000L
    }

    init {
        loadSettings()
        observeTargetFolders()
        observeFileDeletions()
        observeAppLifecycle()
        observeDialogSearchQuery()
        val savedChanges: List<PendingChange>? = savedStateHandle["pendingChanges"]
        if (savedChanges != null) {
            _uiState.update { currentState ->
                val summary = processSummaryLists(savedChanges, currentState.folderIdToNameMap)
                currentState.copy(
                    pendingChanges = savedChanges,
                    toDelete = summary.toDelete,
                    toKeep = summary.toKeep,
                    toConvert = summary.toConvert,
                    groupedMoves = summary.groupedMoves
                )
            }
        }
    }

    override fun onCleared() {
        logJitSummary()
        super.onCleared()
    }

    private fun logJitSummary() {
        val count = unindexedFileCounter.get()
        if (count > 0) {
            Log.d(jitlogTag, "Session Summary: Queued $count un-indexed files for MediaStore pre-warming.")
        }
    }

    private fun observeAppLifecycle() {
        viewModelScope.launch {
            appLifecycleEventBus.appResumeEvent.collect {
                validateStateAndRefreshData()
            }
        }
    }

    private fun observeDialogSearchQuery() {
        viewModelScope.launch {
            _dialogSearchQuery
                .debounce(200L)
                .distinctUntilChanged()
                .collect { query ->
                    folderSearchManager.updateSearchQuery(query)
                }
        }
    }

    private suspend fun validateStateAndRefreshData() {
        // No need to call invalidate here, as the BaseActivity -> MainViewModel flow handles it.
        var toastToShow: String? = null

        val currentFavorites = preferencesRepository.targetFavoriteFoldersFlow.first()
        if (currentFavorites.isNotEmpty()) {
            val existenceMap = mediaRepository.getFolderExistence(currentFavorites)
            val missingFavorites = currentFavorites.filter { existenceMap[it] == false }
            if (missingFavorites.isNotEmpty()) {
                missingFavorites.forEach { preferencesRepository.removeTargetFavoriteFolder(it) }
                toastToShow = context.resources.getQuantityString(
                    R.plurals.target_favorite_removed_toast,
                    missingFavorites.size,
                    missingFavorites.size
                )
            }
        }

        val sessionFolders = newlyAddedTargetFolders.value.keys
        if (sessionFolders.isNotEmpty()) {
            val existenceMap = mediaRepository.getFolderExistence(sessionFolders)
            val missingSessionFolders = sessionFolders.filter { existenceMap[it] == false }
            if (missingSessionFolders.isNotEmpty()) {
                newlyAddedTargetFolders.update { currentMap ->
                    currentMap.filterKeys { it !in missingSessionFolders }
                }
            }
        }

        val currentState = _uiState.value
        if (currentState.pendingChanges.isNotEmpty()) {
            val validChanges = fileOperationsHelper.filterExistingFiles(currentState.pendingChanges)
            if (validChanges.size != currentState.pendingChanges.size) {
                _uiState.update { state ->
                    val summary = processSummaryLists(validChanges, state.folderIdToNameMap)
                    state.copy(
                        pendingChanges = validChanges,
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    )
                }
                savedStateHandle["pendingChanges"] = ArrayList(validChanges)
                if (toastToShow == null) {
                    toastToShow = context.getString(R.string.refreshed_external_changes)
                }
            }
        }

        toastToShow?.let { showToast(it) }

        initializeMedia(bucketIds)

        if (currentState.showForgetMediaSearchDialog) {
            showForgetMediaInFolderDialog()
        }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    private fun loadSettings() {
        viewModelScope.launch {
            preferencesRepository.invertSwipeFlow.collect { isInverted -> _invertSwipe = isInverted }
        }
        viewModelScope.launch {
            preferencesRepository.rememberProcessedMediaFlow.collect { remember -> _rememberProcessedMediaEnabled = remember }
        }
        viewModelScope.launch {
            preferencesRepository.processedMediaPathsFlow.collect { paths ->
                processedMediaIds = if (_rememberProcessedMediaEnabled) paths else emptySet()
            }
        }
        viewModelScope.launch {
            preferencesRepository.defaultVideoSpeedFlow.collect { speed ->
                _defaultVideoSpeed = speed
                if (_uiState.value.currentItem?.isVideo == true) {
                    _uiState.update { it.copy(videoPlaybackSpeed = speed) }
                }
            }
        }
        viewModelScope.launch {
            preferencesRepository.useLegacyFolderIconsFlow.collect {
                _uiState.update { s -> s.copy(useLegacyFolderIcons = it) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.summaryViewModeFlow.collect { _uiState.update { s -> s.copy(summaryViewMode = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.compactFolderViewFlow.collect { _uiState.update { s -> s.copy(compactFoldersView = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.hideFilenameFlow.collect { _uiState.update { s -> s.copy(hideFilename = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.defaultAlbumCreationPathFlow.collect { _uiState.update { s -> s.copy(defaultCreationPath = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.themeFlow.collectLatest { theme ->
                _uiState.update { it.copy(currentTheme = theme) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.hideSkipButtonFlow.collectLatest { isHidden ->
                _uiState.update { it.copy(isSkipButtonHidden = isHidden) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.useFullScreenSummarySheetFlow.collect { useFullScreen ->
                _uiState.update { it.copy(useFullScreenSummarySheet = useFullScreen) }
            }
        }
        viewModelScope.launch {
            val initialExpandedState = preferencesRepository.bottomBarExpandedFlow.first()
            _uiState.update { it.copy(isFolderBarExpanded = initialExpandedState) }
        }
        viewModelScope.launch {
            preferencesRepository.fullScreenSwipeFlow.collect { enabled ->
                _uiState.update { it.copy(fullScreenSwipe = enabled) }
            }
        }
    }

    private fun observeTargetFolders() {
        viewModelScope.launch {
            combine(
                preferencesRepository.targetFavoriteFoldersFlow,
                newlyAddedTargetFolders,
                sessionHiddenTargetFolders
            ) { favorites, newlyAdded, sessionHidden ->
                _uiState.update { it.copy(targetFavorites = favorites) }

                val allVisiblePaths = (favorites + newlyAdded.keys).toSet() - sessionHidden
                val folderDetails = if (allVisiblePaths.isNotEmpty()) {
                    mediaRepository.getFoldersFromPaths(allVisiblePaths)
                } else {
                    emptyList()
                }

                val allDetailsMap = folderDetails.toMap() + newlyAdded
                val finalTargetFolders = allVisiblePaths.mapNotNull { path ->
                    allDetailsMap[path]?.let { name -> path to name }
                }
                _uiState.update {
                    it.copy(
                        targetFolders = finalTargetFolders,
                        folderIdToNameMap = it.folderIdToNameMap + allDetailsMap
                    )
                }
            }.collect()
        }
    }

    private fun observeFileDeletions() {
        viewModelScope.launch {
            eventBus.events.collect { event ->
                if (event is FileModificationEvent.FilesDeleted) {
                    val deletedIds = event.paths.toSet()
                    _uiState.update { currentState ->
                        val newMediaList = currentState.allMediaItems.filterNot { it.id in deletedIds }
                        val newPendingChanges = currentState.pendingChanges.filterNot { it.item.id in deletedIds }
                        val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)
                        savedStateHandle["pendingChanges"] = ArrayList(newPendingChanges)

                        var newCurrentIndex = currentState.currentIndex
                        var newCurrentItem = currentState.currentItem
                        var newIsSortingComplete = currentState.isSortingComplete

                        if (currentState.currentItem?.id in deletedIds) {
                            prewarmNextImages()
                            // Current item was deleted, need to find the next one
                            val allProcessedIds = sessionProcessedMediaIds +
                                    (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet()) +
                                    newPendingChanges.map { it.item.id }.toSet() +
                                    currentState.sessionSkippedMediaIds

                            // search from the *new* list at the *old* index
                            val searchStartIndex = currentState.currentIndex.coerceAtMost(if (newMediaList.isEmpty()) 0 else newMediaList.lastIndex)

                            val nextIndexInList = newMediaList
                                .drop(searchStartIndex)
                                .indexOfFirst { it.id !in allProcessedIds }

                            if (nextIndexInList != -1) {
                                newCurrentIndex = searchStartIndex + nextIndexInList
                                newCurrentItem = newMediaList.getOrNull(newCurrentIndex)
                                newIsSortingComplete = newCurrentItem == null
                            } else {
                                newCurrentItem = null
                                newIsSortingComplete = true
                            }
                        } else if (currentState.currentItem != null) {
                            // Current item was not deleted. Adjust index if needed.
                            // Count how many items *before* the current one were deleted.
                            val deletedBeforeCount = currentState.allMediaItems
                                .take(currentState.currentIndex)
                                .count { it.id in deletedIds }
                            newCurrentIndex = currentState.currentIndex - deletedBeforeCount
                        }

                        currentState.copy(
                            allMediaItems = newMediaList,
                            pendingChanges = newPendingChanges,
                            currentItem = newCurrentItem,
                            currentIndex = newCurrentIndex,
                            isSortingComplete = newIsSortingComplete,
                            toDelete = summary.toDelete,
                            toKeep = summary.toKeep,
                            toConvert = summary.toConvert,
                            groupedMoves = summary.groupedMoves
                        )
                    }
                }
            }
        }
    }

    /** Clears every piece of per-session state; preferences/theme/target
     *  folders (driven by their own flows) are preserved. */
    private fun resetSessionState() {
        initializeJob?.cancel()
        initializeJob = null
        sessionProcessedMediaIds.clear()
        processedMediaIds = emptySet()
        unindexedFileCounter.set(0)
        savedStateHandle["pendingChanges"] = null
        _uiState.update {
            it.copy(
                isLoading = true, allMediaItems = emptyList(), currentIndex = 0,
                currentItem = null, error = null, pendingChanges = emptyList(),
                showSummarySheet = false, isApplyingChanges = false,
                toastMessage = null, isSortingComplete = false,
                showAddTargetFolderDialog = false, showForgetMediaSearchDialog = false,
                showSuccessAnimation = false, showMediaItemMenu = false,
                showRenameDialogForPath = null, showConfirmExitDialog = false,
                videoPlaybackPosition = 0L, isCurrentItemPendingConversion = false,
                sessionSkippedMediaIds = emptySet(), toDelete = emptyList(),
                toKeep = emptyList(), toConvert = emptyList(), groupedMoves = emptyList()
            )
        }
    }

    fun initializeMedia(sourceBucketIds: List<String>) {
        // Month hand-off token check FIRST, before the already-loaded
        // early-return: a reused ViewModel handed a NEW month session
        // over the same bucketIds must not keep showing the old session.
        // Fail-safe on process death: saved token but store gone -> do
        // NOT fall back to loading whole folders (broader scope).
        val savedMonthToken: String? = savedStateHandle["monthSessionToken"]
        val storeSnapshot = MonthSessionStore.snapshot
        val tokenChanged = savedMonthToken != storeSnapshot?.token
        // bucketIds empty = fresh ViewModel restored after process death;
        // non-empty = same instance reused for a folder session, which is
        // a legitimate token change handled by the reset below.
        if (savedMonthToken != null && storeSnapshot == null && this.bucketIds.isEmpty()) {
            resetSessionState()
            this.bucketIds = sourceBucketIds
            _uiState.update {
                it.copy(isLoading = false, isSortingComplete = true, currentItem = null,
                    allMediaItems = emptyList(),
                    error = context.getString(R.string.failed_load_media_prefix, "session expired"))
            }
            return
        }
        if (!tokenChanged && this.bucketIds == sourceBucketIds &&
            !_uiState.value.isLoading && _uiState.value.allMediaItems.isNotEmpty()
        ) return
        if (tokenChanged) {
            // New hand-off (or month -> folder): adopt token, full reset
            // so no pending/skip/processed state leaks across sessions.
            savedStateHandle["monthSessionToken"] = storeSnapshot?.token
            resetSessionState()
        } else {
            initializeJob?.cancel()
        }
        this.bucketIds = sourceBucketIds
        unindexedFileCounter.set(0)
        // Capture this session's order once; never re-read the global
        // store mid-load, where a newer hand-off could contaminate us.
        val monthOrder = storeSnapshot?.orderedItemIds ?: emptyList()
        val orderIndex = monthOrder.withIndex().associate { it.value to it.index }

        initializeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, allMediaItems = emptyList(), currentIndex = 0, currentItem = null, isSortingComplete = false) }

            try {
                val initialLayout = folderBarLayout.first()
                val lastExpandedState = preferencesRepository.bottomBarExpandedFlow.first()
                _uiState.update { it.copy(isFolderBarExpanded = initialLayout == FolderBarLayout.VERTICAL || lastExpandedState) }

                val latestProcessedPaths = if (_rememberProcessedMediaEnabled) {
                    preferencesRepository.processedMediaPathsFlow.first()
                } else {
                    emptySet()
                }
                processedMediaIds = latestProcessedPaths

                var initialItemFound = false
                val allItems = mutableListOf<MediaItem>()

                mediaRepository.getMediaFromBuckets(bucketIds)
                    .onCompletion {
                        if (!initialItemFound) {
                            _uiState.update {
                                it.copy(isLoading = false, isSortingComplete = true, currentItem = null, allMediaItems = allItems.toList())
                            }
                        }
                    }
                    .collect { rawBatch ->
                        val newBatch = if (monthOrder.isEmpty()) rawBatch else {
                            rawBatch.filter { it.id in orderIndex }
                        }
                        val unindexedInBatch = newBatch.filter { it.uri.scheme == "file" }.map { it.id }
                        if (unindexedInBatch.isNotEmpty()) {
                            unindexedFileCounter.addAndGet(unindexedInBatch.size)
                            viewModelScope.launch(Dispatchers.IO) {
                                Log.d(jitlogTag, "Queueing ${unindexedInBatch.size} un-indexed files for background pre-warming.")
                                thumbnailPrewarmer.prewarm(unindexedInBatch)
                            }
                        }

                        allItems.addAll(newBatch)
                        if (monthOrder.isNotEmpty()) {
                            allItems.sortBy { orderIndex[it.id] ?: Int.MAX_VALUE }
                        }

                        if (!initialItemFound) {
                            val allProcessedIds = sessionProcessedMediaIds + processedMediaIds + _uiState.value.sessionSkippedMediaIds
                            val firstUnprocessedIndex = allItems.indexOfFirst { it.id !in allProcessedIds }
                            if (firstUnprocessedIndex != -1) {
                                initialItemFound = true
                                _uiState.update {
                                    it.copy(
                                        allMediaItems = allItems.toList(),
                                        isLoading = false,
                                        currentIndex = firstUnprocessedIndex,
                                        currentItem = allItems[firstUnprocessedIndex],
                                        videoPlaybackPosition = 0L,
                                        videoPlaybackSpeed = _defaultVideoSpeed,
                                        isCurrentItemPendingConversion = false
                                    )
                                }
                                prewarmNextImages()
                            }
                        } else {
                            _uiState.update { it.copy(allMediaItems = allItems.toList()) }
                        }
                    }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errorMessage = context.getString(R.string.failed_load_media_prefix, e.message)
                _uiState.update { it.copy(isLoading = false, error = errorMessage) }
            }
        }
    }

    private fun processSummaryLists(changes: List<PendingChange>, folderIdToNameMap: Map<String, String>): SummaryLists {
        val toDelete = changes.filter { it.action is SwiperAction.Delete || it.action is SwiperAction.ScreenshotAndDelete }
        val toKeep = changes.filter { it.action is SwiperAction.Keep }
        val toConvert = changes.filter {
            it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
        }

        val movedChanges = changes.filter { it.action is SwiperAction.Move }
        val groupedMoves = movedChanges
            .groupBy { (it.action as SwiperAction.Move).targetFolderPath }
            .toList()
            .sortedBy { (folderId, _) -> folderIdToNameMap[folderId]?.lowercase() ?: folderId }

        return SummaryLists(toDelete, toKeep, toConvert, groupedMoves)
    }

    private fun processAndAdvance(change: PendingChange? = null, skipCurrent: Boolean = false, expectedItemId: String? = null) {
        if (_uiState.value.isApplyingChanges) return
        change?.let { coilPreloader.preload(listOf(it.item)) }
        prewarmNextImages()

        // Synchronous atomic update (was viewModelScope.launch): two rapid
        // swipes captured the same currentItem and both appended a decision,
        // advancing twice and skipping an unseen file. Now the first swipe
        // advances currentItem immediately, so the second swipe's change no
        // longer matches currentItem and is rejected below.
        _uiState.update { currentState ->
                val itemToProcess = currentState.currentItem ?: return@update currentState
                if (expectedItemId != null && expectedItemId != itemToProcess.id) {
                    return@update currentState
                }
                if (change != null && change.item.id != itemToProcess.id) {
                    Log.w(logTag, "Ignoring stale swipe decision for [redacted]; current is [redacted]")
                    return@update currentState
                }
                if (change != null && currentState.pendingChanges.any {
                        it.item.id == change.item.id && it.action::class == change.action::class
                    }) {
                    Log.w(logTag, "Ignoring duplicate pending decision for [redacted]")
                    return@update currentState
                }

                // Step 1: Determine new lists of changes and skips
                val newPendingChanges = if (change != null) {
                    currentState.pendingChanges + change
                } else {
                    currentState.pendingChanges
                }
                val newSkippedIds = if (skipCurrent) {
                    currentState.sessionSkippedMediaIds + itemToProcess.id
                } else {
                    currentState.sessionSkippedMediaIds
                }

                savedStateHandle["pendingChanges"] = if (newPendingChanges.isNotEmpty()) ArrayList(newPendingChanges) else null

                // Step 2: Find the next item to display
                val allProcessedIds = sessionProcessedMediaIds +
                        (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet()) +
                        newPendingChanges.map { it.item.id }.toSet() +
                        newSkippedIds

                val nextIndexInList = currentState.allMediaItems
                    .drop(currentState.currentIndex + 1)
                    .indexOfFirst { it.id !in allProcessedIds }

                val nextItem: MediaItem?
                val nextIndex: Int
                val isSortingComplete: Boolean

                if (nextIndexInList != -1) {
                    val actualIndex = currentState.currentIndex + 1 + nextIndexInList
                    nextIndex = actualIndex
                    nextItem = currentState.allMediaItems.getOrNull(actualIndex)
                    isSortingComplete = nextItem == null
                } else {
                    nextIndex = currentState.currentIndex // Keep index, but item becomes null
                    nextItem = null
                    isSortingComplete = true
                }

                // Step 3: Recalculate summary lists
                val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)

                // Step 4: Return the new, fully-formed state
                currentState.copy(
                    pendingChanges = newPendingChanges,
                    sessionSkippedMediaIds = newSkippedIds,
                    currentIndex = nextIndex,
                    currentItem = nextItem,
                    isSortingComplete = isSortingComplete,
                    showSummarySheet = isSortingComplete && newPendingChanges.isNotEmpty(),
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = false,
                    toDelete = summary.toDelete,
                    toKeep = summary.toKeep,
                    toConvert = summary.toConvert,
                    groupedMoves = summary.groupedMoves
                )
        }
    }

    fun handleSwipeLeft() {
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, if (_invertSwipe) SwiperAction.Keep(currentItem) else SwiperAction.Delete(currentItem))
        processAndAdvance(change)
    }

    fun handleSwipeRight() {
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, if (_invertSwipe) SwiperAction.Delete(currentItem) else SwiperAction.Keep(currentItem))
        processAndAdvance(change)
    }

    /**
     * Direct "delete" decision for button UI: always [SwiperAction.Delete],
     * regardless of the invert-swipe preference (which only remaps gestures).
     */
    fun decideDelete() {
        val currentItem = _uiState.value.currentItem ?: return
        processAndAdvance(PendingChange(currentItem, SwiperAction.Delete(currentItem)))
    }

    /**
     * Direct "keep" decision for button UI: always [SwiperAction.Keep],
     * regardless of the invert-swipe preference (which only remaps gestures).
     */
    fun decideKeep() {
        val currentItem = _uiState.value.currentItem ?: return
        processAndAdvance(PendingChange(currentItem, SwiperAction.Keep(currentItem)))
    }

    /**
     * Makes the item at [index] in [SwiperUiState.allMediaItems] the current
     * one, dropping any pending change and any session skip recorded for it
     * so it can be decided again. No-op while changes are being applied or
     * when [index] is out of range.
     */
    fun jumpToIndex(index: Int) {
        val state = _uiState.value
        if (state.isApplyingChanges || index !in state.allMediaItems.indices) return
        _uiState.update { currentState ->
            // Re-check inside the atomic update: state may have moved on
            // between the guard above and here.
            if (currentState.isApplyingChanges || index !in currentState.allMediaItems.indices) {
                return@update currentState
            }
            val targetItem = currentState.allMediaItems[index]
            val hasPendingForTarget = currentState.pendingChanges.any { it.item.id == targetItem.id }
            val wasSkipped = targetItem.id in currentState.sessionSkippedMediaIds
            if (currentState.currentIndex == index &&
                currentState.currentItem?.id == targetItem.id &&
                !hasPendingForTarget && !wasSkipped
            ) {
                return@update currentState
            }
            val newPendingChanges = currentState.pendingChanges.filterNot { it.item.id == targetItem.id }
            savedStateHandle["pendingChanges"] =
                if (newPendingChanges.isNotEmpty()) ArrayList(newPendingChanges) else null
            val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)
            currentState.copy(
                pendingChanges = newPendingChanges,
                sessionSkippedMediaIds = currentState.sessionSkippedMediaIds - targetItem.id,
                currentIndex = index,
                currentItem = targetItem,
                isSortingComplete = false,
                showSummarySheet = false,
                error = null,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion = false,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )
        }
        prewarmNextImages()
    }

    fun handleSwipeDown() {
        val currentItem = _uiState.value.currentItem ?: return
        viewModelScope.launch {
            when(swipeDownAction.first()) {
                SwipeDownAction.NONE -> { /* Do nothing */ }
                SwipeDownAction.MOVE_TO_EDIT -> moveToEditFolder()
                SwipeDownAction.SKIP_ITEM -> handleSkip()
                SwipeDownAction.ADD_TARGET_FOLDER -> showAddTargetFolderDialog()
                SwipeDownAction.SHARE -> shareCurrentItem()
                SwipeDownAction.OPEN_WITH -> openCurrentItem()
            }
        }
    }

    fun handleSkip() {
        val itemId = _uiState.value.currentItem?.id ?: return
        processAndAdvance(skipCurrent = true, expectedItemId = itemId)
    }

    fun moveToFolder(folderPath: String) {
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, SwiperAction.Move(currentItem, folderPath))
        processAndAdvance(change)
    }

    fun addScreenshotChange(timestampMicros: Long) {
        viewModelScope.launch {
            val currentItem = _uiState.value.currentItem ?: return@launch
            if (!currentItem.isVideo || _uiState.value.isCurrentItemPendingConversion) return@launch

            val deleteAfter = screenshotDeletesVideo.first()
            // The user may have swiped away while the preference was read.
            if (_uiState.value.currentItem?.id != currentItem.id) return@launch
            if (_uiState.value.pendingChanges.any {
                    it.item.id == currentItem.id &&
                        (it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete)
                }) return@launch
            val change = if (deleteAfter) {
                PendingChange(currentItem, SwiperAction.ScreenshotAndDelete(currentItem, timestampMicros))
            } else {
                PendingChange(currentItem, SwiperAction.Screenshot(currentItem, timestampMicros))
            }

            if (deleteAfter) {
                processAndAdvance(change)
            } else {
                // Just add the change without advancing
                _uiState.update { currentState ->
                    val newChanges = currentState.pendingChanges + change
                    val summary = processSummaryLists(newChanges, currentState.folderIdToNameMap)
                    currentState.copy(
                        pendingChanges = newChanges,
                        isCurrentItemPendingConversion = true,
                        toastMessage = context.getString(R.string.added_screenshot_toast),
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    ).also {
                        savedStateHandle["pendingChanges"] = ArrayList(newChanges)
                        coilPreloader.preload(listOf(change.item))
                    }
                }
            }
            dismissMediaItemMenu()
        }
    }

    fun moveToEditFolder() {
        val currentItem = _uiState.value.currentItem ?: return
        viewModelScope.launch {
            val parentPath = withContext(Dispatchers.IO) {
                try {
                    File(currentItem.id).parent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(logTag, "Could not determine parent path for [redacted] (${e.javaClass.simpleName})")
                    null
                }
            }

            if (parentPath != null) {
                val localizedFolderName = context.getString(R.string.folder_name_to_edit)
                val toEditPath = File(parentPath, localizedFolderName).absolutePath
                val toEditName = localizedFolderName

                // Ensure the folder is known to the UI, even if it doesn't exist yet.
                // This prevents a flicker or missing folder name in the summary sheet.
                if (!_uiState.value.folderIdToNameMap.containsKey(toEditPath)) {
                    _uiState.update {
                        it.copy(folderIdToNameMap = it.folderIdToNameMap + (toEditPath to toEditName))
                    }
                }

                moveToFolder(toEditPath)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.could_not_find_parent)) }
            }
            dismissMediaItemMenu()
        }
    }

    /**
     * Applies all pending changes. Items marked for deletion go to the trash
     * by default; with [permanentDelete] they are deleted permanently via
     * the gateway, which requires the explicit-confirmation token built
     * here — callers must only pass true after the user confirmed the
     * permanent deletion in a dialog. Originals of screenshot conversions
     * always go to the trash, even with [permanentDelete].
     */
    fun applyChanges(permanentDelete: Boolean = false) {
        if (!applyInProgress.compareAndSet(false, true)) {
            Log.w(logTag, "applyChanges ignored: already in progress")
            return
        }
        _uiState.update { it.copy(isApplyingChanges = true) }
        viewModelScope.launch {
          try {

            val initialChanges = _uiState.value.pendingChanges
            if (initialChanges.isEmpty()) {
                Log.d(logTag, "applyChanges: No pending changes. Completing.")
                _uiState.update { it.copy(isApplyingChanges = false) }
                return@launch
            }
            Log.d(logTag, "applyChanges: Found ${initialChanges.size} initial pending changes.")

            val validatedChanges = fileOperationsHelper.filterExistingFiles(initialChanges)
            val missingCount = initialChanges.size - validatedChanges.size

            if (missingCount > 0) {
                showToast(context.resources.getQuantityString(R.plurals.files_skipped_missing_toast, missingCount, missingCount))
                _uiState.update { currentState ->
                    val summary = processSummaryLists(validatedChanges, currentState.folderIdToNameMap)
                    currentState.copy(
                        pendingChanges = validatedChanges,
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    )
                }
                savedStateHandle["pendingChanges"] = ArrayList(validatedChanges)
            }

            if (validatedChanges.isEmpty()) {
                Log.d(logTag, "applyChanges: All pending changes were for non-existent files. Aborting.")
                _uiState.update { it.copy(isApplyingChanges = false, showSummarySheet = false) }
                return@launch
            }

            val finalChanges = synchronizeUnindexedChanges(validatedChanges)
            if (finalChanges == null) {
                _uiState.update { it.copy(isApplyingChanges = false, error = "Failed to sync with MediaStore.") }
                return@launch
            }

            val conversionActions = finalChanges.filter {
                it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
            }
            val conversionResults = mutableMapOf<String, MediaItem>()
            var conversionSuccess = true
            if (conversionActions.isNotEmpty()) {
                val quality = screenshotJpegQuality.first().toIntOrNull() ?: 90
                data class ConversionOutcome(
                    val itemId: String,
                    val newItem: MediaItem?,
                    val trashOutcome: Esito?
                )
                val conversionJobs = conversionActions.map { change ->
                    async {
                        when (val action = change.action) {
                            is SwiperAction.Screenshot -> ConversionOutcome(
                                itemId = change.item.id,
                                newItem = fileOperationsHelper
                                    .convertVideoToImage(change.item, action.timestampMicros, quality)
                                    .getOrNull(),
                                trashOutcome = null
                            )
                            is SwiperAction.ScreenshotAndDelete -> {
                                // Safe order is inside the helper: verified
                                // conversion first, original to trash only
                                // after success. Never fall back to a
                                // permanent repository delete here.
                                val converted = fileOperationsHelper
                                    .convertiECestinaOriginale(change.item, action.timestampMicros, quality)
                                    .getOrNull()
                                ConversionOutcome(
                                    itemId = change.item.id,
                                    newItem = converted?.first,
                                    trashOutcome = converted?.second
                                )
                            }
                            else -> ConversionOutcome(change.item.id, null, null)
                        }
                    }
                }
                conversionJobs.awaitAll().forEach { outcome ->
                    if (outcome.newItem == null) {
                        conversionSuccess = false
                        Log.w(logTag, "Screenshot conversion failed; original kept")
                    } else {
                        conversionResults[outcome.itemId] = outcome.newItem
                    }
                    outcome.trashOutcome?.let { trashOutcome ->
                        if (trashOutcome !is Esito.Fatto && trashOutcome !is Esito.GiaAssente) {
                            conversionSuccess = false
                            Log.w(logTag, "Screenshot original was not trashed (${trashOutcome.javaClass.simpleName})")
                        }
                    }
                }
            }

            val finalMoveMap = mutableMapOf<String, String>()
            val itemsToDelete = mutableListOf<MediaItem>()
            // Originals of screenshot conversions: always trash, never
            // permanent, even when permanentDelete is true.
            val screenshotOriginalsToTrash = mutableListOf<MediaItem>()

            for ((itemId, changes) in finalChanges.groupBy { it.item.id }) {
                val originalItem = changes.first().item
                val wasConverted = conversionResults.containsKey(itemId)
                val newImageItem = conversionResults[itemId]

                val hasMove = changes.any { it.action is SwiperAction.Move }
                val hasDelete = changes.any { it.action is SwiperAction.Delete }
                val hasScreenshotAndDelete = changes.any { it.action is SwiperAction.ScreenshotAndDelete }
                val hasConversionAction = changes.any {
                    it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
                }

                if (hasScreenshotAndDelete) {
                    // convertiECestinaOriginale has already trashed the
                    // original after a verified conversion. If either step
                    // failed, keep the original: no permanent-delete fallback.
                    if (newImageItem != null) {
                        changes.find { it.action is SwiperAction.Move }?.let { moveChange ->
                            val moveAction = moveChange.action as SwiperAction.Move
                            finalMoveMap[newImageItem.id] = moveAction.targetFolderPath
                        }
                    }
                } else if (wasConverted && newImageItem != null) {
                    if (hasMove) {
                        val moveAction = changes.first { it.action is SwiperAction.Move }.action as SwiperAction.Move
                        finalMoveMap[newImageItem.id] = moveAction.targetFolderPath
                    }
                    if (hasDelete) {
                        screenshotOriginalsToTrash.add(originalItem)
                    }
                } else {
                    if (hasMove) {
                        val moveAction = changes.first { it.action is SwiperAction.Move }.action as SwiperAction.Move
                        finalMoveMap[originalItem.id] = moveAction.targetFolderPath
                    } else if (hasDelete && !hasConversionAction) {
                        itemsToDelete.add(originalItem)
                    }
                }
            }

            var success = conversionSuccess
            var moveResults: Map<String, MediaItem> = emptyMap()

            if (finalMoveMap.isNotEmpty()) {
                Log.d(logTag, "Executing move for ${finalMoveMap.size} files.")
                moveResults = mediaRepository.moveMedia(finalMoveMap.keys.toList(), finalMoveMap.values.toList())
                if (moveResults.size != finalMoveMap.size) success = false
            }

            if (itemsToDelete.isNotEmpty()) {
                if (permanentDelete) {
                    Log.d(logTag, "Executing permanent delete for ${itemsToDelete.size} files.")
                    val esiti = fileOperationsHelper.eliminaDefinitiva(
                        itemsToDelete,
                        ConfermaDefinitiva.daDialogoUtente(
                            Origine.MANUALE,
                            context.getString(R.string.review_permanent_delete_reason)
                        )
                    )
                    if (esiti.size != itemsToDelete.size ||
                        esiti.any { it !is Esito.Fatto && it !is Esito.GiaAssente }
                    ) {
                        success = false
                    }
                } else {
                    Log.d(logTag, "Executing delete for ${itemsToDelete.size} files.")
                    val deleteSuccess = mediaRepository.deleteMedia(itemsToDelete)
                    if (!deleteSuccess) success = false
                }
            }

            if (screenshotOriginalsToTrash.isNotEmpty()) {
                // Screenshot originals stay recoverable in the trash even
                // when the rest of the deletion is permanent.
                Log.d(logTag, "Moving ${screenshotOriginalsToTrash.size} screenshot originals to trash.")
                val trashSuccess = mediaRepository.deleteMedia(screenshotOriginalsToTrash)
                if (!trashSuccess) success = false
            }

            completeChanges(success, validatedChanges, moveResults)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.e(logTag, "applyChanges failed (${e.javaClass.simpleName})")
            _uiState.update { it.copy(error = context.getString(R.string.failed_apply_changes), showSummarySheet = true) }
          } finally {
            // Never leave the spinner/guard stuck, whatever happened above.
            _uiState.update { it.copy(isApplyingChanges = false) }
            applyInProgress.set(false)
          }
        }
    }


    private suspend fun synchronizeUnindexedChanges(changes: List<PendingChange>): List<PendingChange>? {
        val unindexedChanges = changes.filter { it.item.uri.scheme == "file" }
        if (unindexedChanges.isEmpty()) {
            return changes // No un-indexed items, return original list
        }

        val pathsToScan = unindexedChanges.map { it.item.id }
        Log.d(logTag, "synchronizeUnindexedChanges: Found ${pathsToScan.size} items with file:// URIs. Scanning.")

        val scanSuccess = mediaRepository.scanPathsAndWait(pathsToScan)
        if (!scanSuccess) {
            Log.e(logTag, "synchronizeUnindexedChanges: scanPathsAndWait FAILED.")
            return null
        }

        Log.d(logTag, "synchronizeUnindexedChanges: Scan successful. Fetching refreshed items.")
        val refreshedItemsMap = mediaRepository.getMediaItemsFromPaths(pathsToScan).associateBy { it.id }

        // Create a new list, updating with refreshed items where available
        return changes.map { originalChange ->
            refreshedItemsMap[originalChange.item.id]?.let { refreshedItem ->
                originalChange.copy(item = refreshedItem) // Update with new MediaItem
            } ?: originalChange // Keep original if it failed to index
        }
    }


    private suspend fun completeChanges(
        success: Boolean,
        originalChanges: List<PendingChange>,
        moveResults: Map<String, MediaItem> = emptyMap()
    ) {
        if (success) {
            // Inline (was a nested launch): applyChanges' finally must not
            // release the guard before pending changes are actually cleared.
            run {
                val folderDeltas = mutableMapOf<String, FolderDelta>()

                // Calculate net changes for each folder
                originalChanges.forEach { change ->
                    val item = change.item
                    File(item.id).parent?.let { folderPath ->
                        val currentDelta = folderDeltas.getOrDefault(folderPath, FolderDelta(0, 0L))
                        folderDeltas[folderPath] = currentDelta.copy(
                            itemCountChange = currentDelta.itemCountChange - 1,
                            sizeChange = currentDelta.sizeChange - item.size
                        )
                    }
                }
                moveResults.values.forEach { newItem ->
                    File(newItem.id).parent?.let { folderPath ->
                        val currentDelta = folderDeltas.getOrDefault(folderPath, FolderDelta(0, 0L))
                        folderDeltas[folderPath] = currentDelta.copy(
                            itemCountChange = currentDelta.itemCountChange + 1,
                            sizeChange = currentDelta.sizeChange + newItem.size
                        )
                    }
                }

                if (folderDeltas.isNotEmpty()) {
                    folderUpdateEventBus.post(FolderUpdateEvent.FolderBatchUpdate(folderDeltas))
                }

                // Set for in-session logic, MUST use original paths
                val sessionPathsToRemember = originalChanges.map { it.item.id }.toSet()
                sessionProcessedMediaIds.addAll(sessionPathsToRemember)

                // Set for permanent storage, MUST use final paths for files that still exist
                val permanentPathsToStore = mutableSetOf<String>()
                originalChanges.forEach { change ->
                    when (change.action) {
                        is SwiperAction.Keep, is SwiperAction.Screenshot -> {
                            permanentPathsToStore.add(change.item.id)
                        }
                        is SwiperAction.Move, is SwiperAction.ScreenshotAndDelete -> {
                            // Find the new item from moveResults (if it was moved)
                            // or from conversionResults (if it was a screenshot)
                            val newItem = moveResults[change.item.id]
                            if (newItem != null) {
                                permanentPathsToStore.add(newItem.id)
                            }
                        }
                        is SwiperAction.Delete -> {
                            // Do nothing, the file is gone.
                        }
                    }
                }
                if (_rememberProcessedMediaEnabled && permanentPathsToStore.isNotEmpty()) {
                    withContext(NonCancellable) { preferencesRepository.addProcessedMediaPaths(permanentPathsToStore) }
                }

                // Informational widget only: aggregate counters, recorded
                // solely after the whole apply succeeded.
                val reviewedItems = originalChanges.distinctBy { it.item.id }
                val removedItems = originalChanges
                    .filter {
                        it.action is SwiperAction.Delete ||
                            it.action is SwiperAction.ScreenshotAndDelete
                    }
                    .distinctBy { it.item.id }
                val removedIds = removedItems.map { it.item.id }.toSet()
                val keptCount = originalChanges
                    .filter {
                        it.action is SwiperAction.Keep ||
                            it.action is SwiperAction.Screenshot ||
                            it.action is SwiperAction.Move
                    }
                    .map { it.item.id }
                    .distinct()
                    .count { it !in removedIds }
                StorageInfoWidgetStateStore.recordLastSession(
                    context = context,
                    reviewedCount = reviewedItems.size,
                    keptCount = keptCount,
                    removedCount = removedItems.size,
                    freedBytes = removedItems.sumOf { it.item.size.coerceAtLeast(0L) }
                )

                val emptyChanges = emptyList<PendingChange>()
                val summary = processSummaryLists(emptyChanges, _uiState.value.folderIdToNameMap)
                _uiState.update { it.copy(
                    pendingChanges = emptyChanges,
                    showSummarySheet = false,
                    isApplyingChanges = false,
                    toastMessage = context.getString(R.string.changes_applied_success),
                    toDelete = summary.toDelete,
                    toKeep = summary.toKeep,
                    toConvert = summary.toConvert,
                    groupedMoves = summary.groupedMoves
                )}
                savedStateHandle["pendingChanges"] = null
            }
        } else {
            _uiState.update { it.copy(
                error = context.getString(R.string.failed_apply_changes),
                showSummarySheet = true,
                isApplyingChanges = false
            )}
        }
    }

    fun showAddTargetFolderDialog() {
        _uiState.update { it.copy(showAddTargetFolderDialog = true) }
        val currentTargetPaths = _uiState.value.targetFolders.map { it.first }.toSet()
        val initialPath = _uiState.value.defaultCreationPath

        folderSearchManager.prepareForSearch(
            initialPath = initialPath,
            coroutineScope = viewModelScope,
            excludedFolders = currentTargetPaths
        )
    }

    fun showForgetMediaInFolderDialog() {
        viewModelScope.launch {
            val foldersWithHistory = mediaRepository.getFoldersWithProcessedMedia()
            if (foldersWithHistory.isEmpty()) {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.no_sorted_history_toast)) }
                return@launch
            }
            folderSearchManager.prepareWithPreFilteredList(foldersWithHistory)
            _uiState.update { it.copy(showForgetMediaSearchDialog = true) }
        }
    }

    fun onPathSelected(path: String) {
        folderSearchManager.selectPath(path)
    }

    fun onSearchFocusChanged(isFocused: Boolean) {
        if (!isFocused) {
            folderSearchManager.revertSearchIfEmpty()
        }
    }

    fun dismissAddTargetFolderDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(showAddTargetFolderDialog = false) }
    }

    fun dismissForgetMediaSearchDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(showForgetMediaSearchDialog = false) }
    }

    fun forgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            // Remove from persistent storage
            preferencesRepository.removeProcessedMediaPathsInFolder(folderPath)
            preferencesRepository.removePermanentlySortedFolder(folderPath)

            // Also remove from session-specific history to handle partially-sorted folders
            val removedFromSession = sessionProcessedMediaIds.removeAll { path ->
                try {
                    File(path).parent == folderPath
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
            if (removedFromSession) {
                Log.d(logTag, "Removed session-sorted media from [redacted].")
            }

            _uiState.update { it.copy(toastMessage = context.getString(R.string.forget_success_toast, File(folderPath).name)) }
            // Re-initialize media to reflect the changes immediately
            initializeMedia(bucketIds)
        }
    }


    fun confirmFolderSelection(newFolderName: String, addToFavorites: Boolean, alsoMove: Boolean) {
        val searchState = folderSearchManager.state.value

        if (newFolderName.isNotBlank()) {
            val parentPath = searchState.browsePath ?: searchState.searchQuery
            if (parentPath.isNotBlank()) {
                createAndAddTargetFolder(newFolderName, parentPath, addToFavorites, alsoMove)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_parent_location_toast)) }
            }
        }
        else {
            val importPath = searchState.browsePath
            if (importPath != null) {
                importTargetFolder(importPath, addToFavorites, alsoMove)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_folder_import_toast)) }
            }
        }
    }

    fun resetFolderSelectionToDefault() {
        val defaultPath = _uiState.value.defaultCreationPath
        folderSearchManager.selectPath(defaultPath)
    }

    private fun createAndAddTargetFolder(newFolderName: String, parentPath: String, addToFavorites: Boolean, alsoMove: Boolean) {
        viewModelScope.launch {
            mediaRepository.createNewFolder(newFolderName, parentPath).onSuccess { newFolderPath ->
                lastUsedTargetPath = parentPath
                newlyAddedTargetFolders.update { it + (newFolderPath to newFolderName) }
                sessionHiddenTargetFolders.update { it - newFolderPath }
                folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(newFolderPath, newFolderName))

                if (addToFavorites) {
                    preferencesRepository.addTargetFavoriteFolder(newFolderPath)
                }
                if (alsoMove) {
                    moveToFolder(newFolderPath)
                }
                dismissAddTargetFolderDialog()
            }.onFailure { exception ->
                val errorMessage = context.getString(R.string.error_prefix, exception.message)
                _uiState.update { it.copy(toastMessage = errorMessage) }
            }
        }
    }

    private fun importTargetFolder(path: String, addToFavorites: Boolean, alsoMove: Boolean) {
        viewModelScope.launch {
            lastUsedTargetPath = path
            val name = mediaRepository.getFolderNames(setOf(path))[path] ?: path.substringAfterLast('/')
            newlyAddedTargetFolders.update { it + (path to name) }
            sessionHiddenTargetFolders.update { it - path }
            folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(path, name))

            if (addToFavorites) {
                preferencesRepository.addTargetFavoriteFolder(path)
            }
            if (alsoMove) {
                moveToFolder(path)
            }
            dismissAddTargetFolderDialog()
        }
    }

    fun showFolderMenu(path: String, pressOffset: DpOffset) {
        _uiState.update { it.copy(folderMenuState = FolderMenuState.Visible(path, pressOffset)) }
    }

    fun dismissFolderMenu() {
        _uiState.update { it.copy(folderMenuState = FolderMenuState.Hidden) }
    }

    fun showRenameDialog(path: String) {
        dismissFolderMenu()
        _uiState.update { it.copy(showRenameDialogForPath = path) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(showRenameDialogForPath = null) }
    }

    fun renameTargetFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            fileOperationsHelper.renameFolder(oldPath, newName).onSuccess { newPath ->
                preferencesRepository.updateFolderPath(oldPath, newPath)
                if (newlyAddedTargetFolders.value.containsKey(oldPath)) {
                    newlyAddedTargetFolders.update { (it - oldPath) + (newPath to newName) }
                }
                _uiState.update { currentState ->
                    val currentChanges = currentState.pendingChanges
                    val updatedChanges = currentChanges.map { change ->
                        if (change.action is SwiperAction.Move && change.action.targetFolderPath == oldPath) {
                            change.copy(action = SwiperAction.Move(change.item, newPath))
                        } else {
                            change
                        }
                    }
                    val summary = processSummaryLists(updatedChanges, currentState.folderIdToNameMap)
                    currentState.copy(
                        pendingChanges = updatedChanges,
                        toastMessage = context.getString(R.string.folder_renamed_success),
                        showRenameDialogForPath = null,
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    )
                }
            }.onFailure { error ->
                val errorMessage = context.getString(R.string.error_prefix, error.message)
                _uiState.update { it.copy(
                    toastMessage = errorMessage,
                    showRenameDialogForPath = null
                )}
            }
        }
    }


    fun showMediaItemMenu(offset: DpOffset) {
        _uiState.update { it.copy(showMediaItemMenu = true, mediaItemMenuOffset = offset) }
    }

    fun dismissMediaItemMenu() {
        _uiState.update { it.copy(showMediaItemMenu = false) }
    }

    fun shareCurrentItem() {
        val currentItem = _uiState.value.currentItem ?: return
        dismissMediaItemMenu()
        viewModelScope.launch {
            val shareUri = withContext(Dispatchers.IO) { preparaUriCondivisibile(currentItem) }
            if (shareUri == null) {
                Toast.makeText(context, context.getString(R.string.error_creating_uri), Toast.LENGTH_LONG).show()
                return@launch
            }
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = context.contentResolver.getType(shareUri) ?: currentItem.mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                val chooser = Intent.createChooser(shareIntent, context.getString(R.string.share)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.no_app_to_share), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun openCurrentItem() {
        val currentItem = _uiState.value.currentItem ?: return
        dismissMediaItemMenu()
        viewModelScope.launch {
            val viewUri = withContext(Dispatchers.IO) { preparaUriCondivisibile(currentItem) }
            if (viewUri == null) {
                // Mai fallback file://: FileUriExposedException e grant
                // sull'intero storage. Fail-closed con messaggio.
                Toast.makeText(context, context.getString(R.string.error_creating_uri), Toast.LENGTH_LONG).show()
                return@launch
            }
            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    viewUri,
                    context.contentResolver.getType(viewUri) ?: currentItem.mimeType.ifBlank { null }
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(openIntent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.no_app_to_open), Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * URI sicuro da concedere ad altre app, in ordine:
     * 1. URI MediaStore `content://` dell'item indicizzato (o ritrovato
     *    per path esatto se l'item era `file://` ma e' indicizzato);
     * 2. copia in `cacheDir/shared/` (unico path del FileProvider
     *    cache-only), con cap dimensione, pulizia copie vecchie e nome
     *    casuale sanificato. Nessun fallback `file://`.
     * Da chiamare su Dispatchers.IO.
     */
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
            FileProvider.getUriForFile(context, "${context.packageName}.provider", copia)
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
        Log.w(logTag, "MediaStore lookup for share failed (${e.javaClass.simpleName})")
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

    fun toggleTargetFavorite(folderPath: String) {
        viewModelScope.launch {
            if (folderPath in _uiState.value.targetFavorites) {
                // Unfavorite action
                preferencesRepository.removeTargetFavoriteFolder(folderPath)
                val shouldRemoveFromBar = preferencesRepository.unfavoriteRemovesFromBarFlow.first()
                if (shouldRemoveFromBar) {
                    sessionHiddenTargetFolders.update { it + folderPath }
                    newlyAddedTargetFolders.update { it - folderPath }
                } else {
                    val folderName = _uiState.value.folderIdToNameMap[folderPath]
                    if (folderName != null) {
                        newlyAddedTargetFolders.update { it + (folderPath to folderName) }
                    }
                }
            } else {
                // Favorite action
                sessionHiddenTargetFolders.update { it - folderPath }
                preferencesRepository.addTargetFavoriteFolder(folderPath)
            }
            dismissFolderMenu()
        }
    }

    fun removeTargetFolder(folderPath: String) {
        viewModelScope.launch {
            sessionHiddenTargetFolders.update { it + folderPath }
            newlyAddedTargetFolders.update { it - folderPath }
            dismissFolderMenu()
        }
    }

    fun onNavigateUp() {
        logJitSummary()
        if (_uiState.value.pendingChanges.isNotEmpty()) {
            _uiState.update { it.copy(showConfirmExitDialog = true) }
        } else {
            sessionHiddenTargetFolders.value = emptySet()
            viewModelScope.launch {
                _navigationEvent.tryEmit(NavigationEvent.NavigateUp)
            }
        }
    }

    fun confirmExit() {
        viewModelScope.launch {
            logJitSummary()
            sessionHiddenTargetFolders.value = emptySet()
            _uiState.update { it.copy(showConfirmExitDialog = false) }
            _navigationEvent.tryEmit(NavigationEvent.NavigateUp)
        }
    }

    fun cancelExit() {
        _uiState.update { it.copy(showConfirmExitDialog = false) }
    }

    fun cancelExitAndShowSummary() {
        _uiState.update { it.copy(showConfirmExitDialog = false, showSummarySheet = true) }
    }

    fun toggleFolderBarExpansion() {
        viewModelScope.launch {
            val isCurrentlyExpanded = _uiState.value.isFolderBarExpanded
            val newExpandedState = !isCurrentlyExpanded
            preferencesRepository.setBottomBarExpanded(newExpandedState)
            _uiState.update { it.copy(isFolderBarExpanded = newExpandedState) }
        }
    }

    fun setFolderBarExpanded(isExpanded: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBottomBarExpanded(isExpanded)
            _uiState.update { it.copy(isFolderBarExpanded = isExpanded) }
        }
    }

    fun showSummarySheet() { _uiState.update { it.copy(showSummarySheet = true) } }
    fun dismissSummarySheet() { _uiState.update { it.copy(showSummarySheet = false) } }

    fun revertLastChange() {
        val lastChange = _uiState.value.pendingChanges.maxByOrNull { it.timestamp }
        if (lastChange != null) {
            revertChange(lastChange)
        }
    }

    fun revertChange(changeToRevert: PendingChange) {
        if (_uiState.value.isApplyingChanges) return
        _uiState.update { currentState ->
            val updatedPendingChanges = currentState.pendingChanges.filterNot { it.timestamp == changeToRevert.timestamp }
            savedStateHandle["pendingChanges"] = ArrayList(updatedPendingChanges)
            val summary = processSummaryLists(updatedPendingChanges, currentState.folderIdToNameMap)

            val originalItemToRestoreId = changeToRevert.item.id
            val restoredItemIndex = currentState.allMediaItems.indexOfFirst { it.id == originalItemToRestoreId }
            val currentSwiperIndex = currentState.currentIndex
            val shouldKeepSheetOpen = currentState.showSummarySheet && updatedPendingChanges.isNotEmpty()

            var finalState = currentState.copy(
                pendingChanges = updatedPendingChanges,
                showSummarySheet = shouldKeepSheetOpen,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )

            // Case 1: The reverted item is the one currently being displayed (or was, if sorting is complete).
            if (currentState.isSortingComplete || currentState.currentItem?.id == originalItemToRestoreId) {
                val isScreenshotRevert = changeToRevert.action is SwiperAction.Screenshot
                if (isScreenshotRevert) {
                    finalState = finalState.copy(isCurrentItemPendingConversion = false)
                }
            }

            // Case 2: The reverted item is a previous item in the swiper list.
            if (restoredItemIndex != -1 && (restoredItemIndex < currentSwiperIndex || currentState.isSortingComplete)) {
                finalState = finalState.copy(
                    currentItem = finalState.allMediaItems[restoredItemIndex],
                    currentIndex = restoredItemIndex,
                    isSortingComplete = false,
                    error = null,
                    videoPlaybackPosition = 0L,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = false
                )
            }
            finalState
        }
    }


    fun resetPendingChanges() {
        if (_uiState.value.isApplyingChanges) return
        _uiState.update { currentState ->
            val emptyChanges = emptyList<PendingChange>()
            val summary = processSummaryLists(emptyChanges, currentState.folderIdToNameMap)
            savedStateHandle["pendingChanges"] = null

            val allProcessedIds = sessionProcessedMediaIds +
                    (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet())
            val firstUnprocessedIndex = currentState.allMediaItems.indexOfFirst { it.id !in allProcessedIds }

            val (newCurrentItem, newCurrentIndex, newIsSortingComplete) = if (firstUnprocessedIndex != -1) {
                Triple(currentState.allMediaItems[firstUnprocessedIndex], firstUnprocessedIndex, false)
            } else {
                Triple(null, currentState.currentIndex, true)
            }

            currentState.copy(
                pendingChanges = emptyChanges,
                sessionSkippedMediaIds = emptySet(),
                showSummarySheet = false,
                isCurrentItemPendingConversion = false,
                currentItem = newCurrentItem,
                currentIndex = newCurrentIndex,
                isSortingComplete = newIsSortingComplete,
                error = null,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )
        }
    }

    fun reviewSkippedItems() {
        _uiState.update { currentState ->
            if (currentState.sessionSkippedMediaIds.isEmpty()) return@update currentState

            val firstSkippedIndex = currentState.allMediaItems.indexOfFirst { it.id in currentState.sessionSkippedMediaIds }

            if (firstSkippedIndex != -1) {
                currentState.copy(
                    currentItem = currentState.allMediaItems[firstSkippedIndex],
                    currentIndex = firstSkippedIndex,
                    isSortingComplete = false,
                    sessionSkippedMediaIds = emptySet(),
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = false
                )
            } else {
                currentState // Should not happen if button is visible, but safe fallback
            }
        }
    }

    fun resetProcessedMedia() {
        viewModelScope.launch {
            preferencesRepository.clearProcessedMediaPaths()
            preferencesRepository.clearPermanentlySortedFolders()
            sessionProcessedMediaIds.clear()
            _uiState.update { it.copy(
                toastMessage = context.getString(R.string.sorted_media_reset_toast),
                sessionSkippedMediaIds = emptySet()
            ) }
            initializeMedia(bucketIds)
        }
    }

    fun toggleSummaryViewMode() {
        viewModelScope.launch {
            val nextMode = when (_uiState.value.summaryViewMode) {
                SummaryViewMode.LIST -> SummaryViewMode.GRID
                SummaryViewMode.GRID -> SummaryViewMode.COMPACT
                SummaryViewMode.COMPACT -> SummaryViewMode.LIST
            }
            preferencesRepository.setSummaryViewMode(nextMode)
        }
    }

    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun saveVideoPlaybackPosition(position: Long) {
        if (position > 0) {
            _uiState.update { it.copy(videoPlaybackPosition = position) }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(videoPlaybackSpeed = speed) }
    }

    fun toggleMute(hasAudio: Boolean) {
        if (_uiState.value.currentItem?.isVideo != true) return

        val currentlyMuted = _uiState.value.isVideoMuted
        if (currentlyMuted) {
            if (hasAudio) {
                _uiState.update { it.copy(isVideoMuted = false) }
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.video_no_audio_toast)) }
            }
        } else {
            _uiState.update { it.copy(isVideoMuted = true) }
        }
    }

    private fun prewarmNextImages() {
        viewModelScope.launch {
            val state = _uiState.value
            if (state.allMediaItems.isEmpty() || state.isSortingComplete) return@launch

            val allProcessedIds = sessionProcessedMediaIds +
                    (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet()) +
                    state.pendingChanges.map { it.item.id }.toSet() +
                    state.sessionSkippedMediaIds

            val nextItems = state.allMediaItems
                .drop(state.currentIndex + 1)
                .filterNot { it.id in allProcessedIds || it.isVideo }
                .take(3)

            if (nextItems.isNotEmpty()) {
                val requests = nextItems.map { ImageRequest.Builder(context).data(it.uri).build() }
                requests.forEach { imageLoader.enqueue(it) }
            }
        }
    }
}

@Parcelize
sealed class SwiperAction : Parcelable {
    @Parcelize
    data class Keep(val item: MediaItem) : SwiperAction()
    @Parcelize
    data class Delete(val item: MediaItem) : SwiperAction()
    @Parcelize
    data class Move(val item: MediaItem, val targetFolderPath: String) : SwiperAction()
    @Parcelize
    data class Screenshot(val item: MediaItem, val timestampMicros: Long = -1L) : SwiperAction()
    @Parcelize
    data class ScreenshotAndDelete(val item: MediaItem, val timestampMicros: Long = -1L) : SwiperAction()
}
