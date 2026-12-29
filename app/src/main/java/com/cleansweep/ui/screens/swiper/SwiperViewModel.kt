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
import com.cleansweep.domain.media.MediaClassification
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.session.MonthPaging
import com.cleansweep.domain.session.MonthPendingAction
import com.cleansweep.domain.session.MonthPendingCodec
import com.cleansweep.domain.session.MonthPendingPersist
import com.cleansweep.domain.session.MonthPendingRecord
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthRedo
import com.cleansweep.domain.session.MonthResumeCodec
import com.cleansweep.domain.session.MonthResumeStage
import com.cleansweep.domain.session.MonthResumeState
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.domain.session.MonthSessions
import com.cleansweep.domain.session.SwiperDecisionKind
import com.cleansweep.domain.session.SwiperDecisionMerge
import com.cleansweep.domain.session.SwiperNavigation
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.parcelize.Parcelize
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

sealed class NavigationEvent {
    data object NavigateUp : NavigationEvent()

    /** Back to the month list, also resetting the home search (R13). */
    data object NavigateUpAndReset : NavigationEvent()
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
    // Explicit pass through skipped items. The skipped set itself is
    // preserved while reviewing: deciding an item removes only that
    // item, skipping again keeps it skipped, and visited ids stop the
    // pass from wrapping forever. Thumbnail navigation exits the pass
    // without changing any decision or skip.
    val isReviewingSkipped: Boolean = false,
    val skippedReviewVisitedIds: Set<String> = emptySet(),
    val useFullScreenSummarySheet: Boolean = false,
    // Matches the preference default until the stored value loads.
    val fullScreenSwipe: Boolean = true,


    // Pre-processed lists for Summary Sheet performance
    val toDelete: List<PendingChange> = emptyList(),
    val toKeep: List<PendingChange> = emptyList(),
    val toConvert: List<PendingChange> = emptyList(),
    val groupedMoves: List<Pair<String, List<PendingChange>>> = emptyList(),

    // A saved-pending write failed and no later write succeeded yet
    // (S3): mirrored from MonthPendingPersist so it survives leaving
    // and re-entering; the screen toasts it without per-swipe spam.
    val monthPersistFailed: Boolean = false,
    // Month session (null/0 in folder sessions). monthDecidedCount counts
    // distinct month items already applied or with a pending decision.
    val sessionMonth: java.time.YearMonth? = null,
    val sessionUnknownDate: Boolean = false,
    val sessionFilter: MediaTypeFilter = MediaTypeFilter.ALL,
    // Review items explicitly excluded (their pending decision was
    // reverted from the sheet). Persisted in the resume cursor so a
    // reopened review keeps them excluded instead of resurrecting
    // them as pending.
    val sessionReviewExcludedIds: Set<String> = emptySet(),
    val monthTotalCount: Int = 0,
    val monthDecidedCount: Int = 0,
    val showRedoMonthConfirm: Boolean = false
) {
    val isMonthSession: Boolean get() = sessionMonth != null || sessionUnknownDate
}

// Helper for pre-processing summary lists to avoid code duplication
private data class MonthInitResult(
    val items: List<MediaItem>,
    val scopeIds: Set<String>,
    val pending: List<PendingChange>,
    val firstIndex: Int,
    val windowEnd: Int,
    val summary: SummaryLists,
    val stage: MonthResumeStage = MonthResumeStage.SWIPER,
    val skippedIds: Set<String> = emptySet(),
    val excludedIds: Set<String> = emptySet(),
    val reviewingSkipped: Boolean = false,
    val skippedReviewVisitedIds: Set<String> = emptySet(),
    val savedResume: MonthResumeState? = null
)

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
    // Month session source: full chronological month from the hand-off
    // store; only a prefix window is exposed in allMediaItems.
    private var monthSourceItems: List<MediaItem> = emptyList()
    private var monthWindowEnd: Int = 0
    // Original ids applied away in this session (delete/move/screenshot-
    // delete), month and folder alike: their file no longer exists at
    // that path, so navigation must never land on them again and redo
    // must never resurrect them from the store snapshot.
    private var sessionRemovedItemIds: Set<String> = emptySet()
    // Folder sessions stream batches: the published list is only a
    // prefix until loading completes, so wrap/completion at its end
    // must wait for the physical end instead of faking either.
    private var folderLoadComplete = true
    private var waitingFolderAdvanceFromIndex: Int? = null
    // Ids deleted externally (e.g. Duplicates) while this session is
    // alive: folder batches still loading must never resurrect them
    // into the published list or land navigation on them.
    private val sessionDeletedItemIds = mutableSetOf<String>()
    // Ids this month session owns (its media-type-filtered items),
    // captured once at init: the merge scope for every pending write
    // (R1) and the membership set for decided counting, instead of
    // rebuilding a HashSet of the whole month on every swipe (R5/R9).
    // Not shrunk when items are deleted mid-session, so their saved
    // pending are still cleaned up by the next scoped write.
    private var monthScopeItemIds: Set<String> = emptySet()
    // Ids still present in monthSourceItems (scope minus mid-session
    // deletions): decided counting intersects with this so a deleted
    // item can never be counted against the shrunk total.
    private var monthSourceItemIds: Set<String> = emptySet()
    // Distinct month items decided (applied this session, remembered
    // processed, or pending), maintained incrementally: full recompute
    // only at init / apply / reset, ±1 deltas on decide/jump/revert,
    // so monthDecidedCount is O(1) on the swipe path (R9).
    private val monthDecidedIds = mutableSetOf<String>()
    // Cached exposed window: expandMonthWindow returns this same list
    // instance while the window end does not grow (R9).
    private var monthExposedItems: List<MediaItem> = emptyList()
    private var monthExposedEnd: Int = -1
    // Pending-write dirty tracking: navigation-only cursor writes can
    // skip re-encoding/re-merging the whole pending set, but a cursor
    // write that coalesces over a not-yet-written decision must carry
    // that decision in the same atomic edit. Sequence guards the
    // dirty flag against a write completing after a newer decision.
    private val monthPendingDirtySequence = AtomicLong(0L)
    private val monthPendingWrittenSequence = AtomicLong(0L)
    // Last scheduled cursor (timestamp-normalised) for write dedupe:
    // lifecycle pause+stop, entry and open/dismiss must not rewrite
    // the whole preferences file for an identical cursor.
    private var lastScheduledCursor: MonthResumeState? = null
    private var lastScheduledCursorJob: Job? = null
    private var lastScheduledCursorFlush = false
    // Intentional exit latch: navigation pause/stop after leaving to
    // home must not reactivate the session for auto-resume.
    private var intentionalExitStarted = false
    // Unresolved partial-apply marker, preserved across persists
    // until pending are applied/discarded.
    private var unresolvedApplyMarker = false
    // Pending persists run through MonthPendingPersist: an
    // application-lifetime scope (leaving the swiper destroys the
    // ViewModel, the last decision must still land, R6) with jobs and
    // generations keyed by month (S2: one month's session can never
    // cancel/invalidate another month's flush; only a global reset
    // invalidates all), one shared write mutex, and a shared
    // persist-failed flag (S3). Shared across instances and Settings
    // so a re-entered month serializes with the previous instance's
    // writes and a Settings reset cannot be undone by a late flush
    // (F1/R1).
    // Last global-reset epoch this session has accounted for (RR1):
    // a reset from Settings while this swiper sits in the back stack
    // bumps MonthPendingPersist.resetEpoch; observing it (and the
    // synchronous check on the decision/persist/apply paths) drops
    // the pre-reset in-memory pending/decided state so it can never
    // be rewritten or applied after the reset.
    private var lastSeenResetEpoch = MonthPendingPersist.resetEpoch.value
    // Anti double-tap guards (R12/R14), like apply. Each is held
    // until the operation (including its re-init) completes, and
    // applyChanges refuses to start while any of them is held, so
    // the two directions cannot race each other (N2).
    private val redoInProgress = AtomicBoolean(false)
    private val resetHistoryInProgress = AtomicBoolean(false)
    private val forgetFolderInProgress = AtomicBoolean(false)
    private val renameFolderInProgress = AtomicBoolean(false)
    // Anti double-tap guard for the exit flush (nit N3): a second tap
    // must not launch a second flush + navigation event.
    private val exitFlushInProgress = AtomicBoolean(false)
    // Process-death fail-safe (N8): token/buckets of the expired month
    // hand-off, so Retry with the same buckets fails safe again instead
    // of widening to a whole-folder session.
    private var expiredMonthToken: String? = null
    private var expiredBucketIds: List<String> = emptyList()
    private var expiredAutoReturnEmitted = false
    // Skipped/excluded ids temporarily outside the current scope
    // (library change / unmounted volume): preserved across cursor
    // writes so a restore prune cannot silently lose them.
    private var preservedSkippedIds: Set<String> = emptySet()
    private var preservedExcludedIds: Set<String> = emptySet()
    private var resumeApplyWasInProgress = false
    private var initializeJob: kotlinx.coroutines.Job? = null
    private var _invertSwipe = false
    private var processedMediaIds = emptySet<String>()
    private var sessionProcessedMediaIds = mutableSetOf<String>()
    private var _rememberProcessedMediaEnabled = true
    private var _defaultVideoSpeed = 1.0f
    private var lastUsedTargetPath: String? = null
    private val unindexedFileCounter = AtomicInteger(0)
    // Folder-session thumbnail prewarm queue (C2): unindexed paths
    // from every loading batch accumulate here and ONE job drains
    // them in chunks, instead of one concurrent prewarm job (scan +
    // MediaStore query) per batch — up to ~78 for a large folder.
    // Guarded by prewarmQueueLock; the drain job runs on IO.
    private val prewarmQueueLock = Any()
    private val prewarmQueue = LinkedHashSet<String>()
    private var prewarmJob: Job? = null
    // Exact strip thumbnail size (56dp in px, R7): prewarming at this
    // size warms the memory-cache entry the strip actually requests,
    // instead of a 256px decode no consumer uses.
    private val stripThumbnailPx: Int by lazy {
        Math.round(56f * context.resources.displayMetrics.density).coerceAtLeast(1)
    }
    private val _dialogSearchQuery = MutableStateFlow("")

    companion object {
        private const val logTag ="SwiperViewModel_DEBUG"
        private const val jitlogTag ="SwiperViewModel_JIT"
        // Cap copia share/open in cacheDir/shared e TTL pulizia.
        private const val MAX_SHARED_COPY_BYTES = 1024L * 1024L * 1024L
        private const val SHARED_COPY_TTL_MS = 24L * 60L * 60L * 1000L
        // Pending+cursor persist coalescing window: rapid swipes or
        // thumbnail jumps collapse into one DataStore edit, while
        // 300ms keeps the process-death/reboot loss window small.
        // Exit, lifecycle pause/stop, review open and apply flush
        // immediately; apply/redo/reset invalidate delayed jobs
        // before clearing, so they cannot resurrect decisions.
        private const val MONTH_PERSIST_COALESCE_MS = 300L
        // Max time confirmExit waits for the flush before navigating;
        // the NonCancellable write still completes afterwards (R6).
        private const val MONTH_PERSIST_FLUSH_TIMEOUT_MS = 2_000L
        // How far past the current item prewarm may scan (R9).
        private const val PREWARM_SCAN_LIMIT = 30
    }

    init {
        // Mirror the shared per-month persist-failed set (S3/RR3)
        // into UI state: only this session's month (or a global
        // reset failure) counts in a month session, so another
        // month's failure neither toasts here nor is cleared by a
        // successful write here.
        viewModelScope.launch {
            MonthPendingPersist.persistFailedMonths.collect {
                _uiState.update { state ->
                    state.copy(
                        monthPersistFailed = MonthPendingPersist.isPersistFailed(
                            MonthPendingCodec.pendingKey(
                                state.sessionMonth, state.sessionUnknownDate
                            )
                        )
                    )
                }
            }
        }
        // Global reset from Settings (or this swiper) while this
        // session is alive in the back stack (RR1): drop pre-reset
        // in-memory state as soon as the epoch moves.
        viewModelScope.launch {
            MonthPendingPersist.resetEpoch.collect { dropPreResetStateIfNeeded() }
        }
        loadSettings()
        observeTargetFolders()
        observeFileDeletions()
        observeAppLifecycle()
        observeDialogSearchQuery()
        // Reclassify restored decisions: a pre-gate folder session
        // may hold a Delete for a TypeScript file MediaStore had
        // indexed as video; it must not become deletable again
        // after process death / upgrade.
        val savedChanges: List<PendingChange>? =
            savedStateHandle.get<List<PendingChange>>("pendingChanges")
                ?.filter { isClassifiedMedia(it.item) }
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
                refreshMonthDecidedIds(validChanges)
                _uiState.update { state ->
                    val summary = processSummaryLists(validChanges, state.folderIdToNameMap)
                    state.copy(
                        pendingChanges = validChanges,
                        monthDecidedCount = if (state.isMonthSession) {
                            monthDecidedIds.size
                        } else {
                            state.monthDecidedCount
                        },
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    )
                }
                savePendingToSavedState(validChanges)
                persistMonthPending(validChanges)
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
                    sessionDeletedItemIds += deletedIds
                    if (monthSourceItems.isNotEmpty()) {
                        monthSourceItems = monthSourceItems.filterNot { it.id in deletedIds }
                        monthSourceItemIds = monthSourceItemIds - deletedIds
                        monthWindowEnd = monthWindowEnd.coerceAtMost(monthSourceItems.size)
                        monthExposedEnd = -1 // source changed: rebuild window
                        monthDecidedIds.removeAll(deletedIds)
                    }
                    var pendingToPersist: List<PendingChange>? = null
                    var cursorChanged = false
                    val preExistingWaitingFromIndex =
                        waitingFolderAdvanceFromIndex
                    _uiState.update { currentState ->
                        pendingToPersist = null
                        cursorChanged = currentState.currentItem?.id in deletedIds ||
                            currentState.sessionSkippedMediaIds.any {
                                it in deletedIds
                            } ||
                            currentState.sessionReviewExcludedIds.any {
                                it in deletedIds
                            }
                        val newMediaList = currentState.allMediaItems.filterNot { it.id in deletedIds }
                        val newPendingChanges = currentState.pendingChanges.filterNot { it.item.id in deletedIds }
                        val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)
                        savePendingToSavedState(newPendingChanges)

                        var newCurrentIndex = currentState.currentIndex
                        var newCurrentItem = currentState.currentItem
                        var newIsSortingComplete = currentState.isSortingComplete
                        var newExposedItems = newMediaList

                        if (currentState.currentItem?.id in deletedIds) {
                            prewarmNextImages()
                            // Current item was deleted, need to find the next one
                            val allProcessedIds = sessionProcessedMediaIds +
                                    (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet()) +
                                    newPendingChanges.map { it.item.id }.toSet() +
                                    currentState.sessionSkippedMediaIds +
                                    sessionRemovedItemIds

                            // Sequential replacement: the item that slid
                            // into the deleted slot is next even if it
                            // was already decided. Only deleting the
                            // last item wraps, and only to remaining
                            // work, so completion is never faked while
                            // earlier items are undecided. In a month
                            // session search the full source, not just
                            // the exposed window.
                            val searchList = if (monthSourceItems.isNotEmpty()) {
                                monthSourceItems
                            } else {
                                newMediaList
                            }
                            // Batch deletions may also remove items
                            // before the current one: successors have
                            // shifted left by that count in the new
                            // list, so adjust before replacing.
                            val deletedBeforeCount = currentState.allMediaItems
                                .take(currentState.currentIndex)
                                .count { it.id in deletedIds }
                            val adjustedRemovedIndex =
                                currentState.currentIndex - deletedBeforeCount
                            val nextIndexInList =
                                SwiperNavigation.replacementIndexAfterRemoval(
                                    itemCount = searchList.size,
                                    removedIndex = adjustedRemovedIndex,
                                    isTraversable = { index ->
                                        searchList[index].id !in sessionRemovedItemIds
                                    }
                                ) { index ->
                                    searchList[index].id !in allProcessedIds
                                }
                            if (monthSourceItems.isEmpty() &&
                                !folderLoadComplete &&
                                (nextIndexInList < 0 ||
                                    nextIndexInList < adjustedRemovedIndex)
                            ) {
                                // Published prefix ended: successor may
                                // still be loading. Wait for it instead
                                // of wrapping/completing early.
                                waitingFolderAdvanceFromIndex =
                                    adjustedRemovedIndex - 1
                                newCurrentIndex = adjustedRemovedIndex
                                    .coerceAtLeast(0)
                                newCurrentItem = null
                                newIsSortingComplete = false
                            } else

                            if (nextIndexInList != -1) {
                                newCurrentIndex = nextIndexInList
                                newCurrentItem = searchList.getOrNull(newCurrentIndex)
                                newIsSortingComplete = newCurrentItem == null
                                if (monthSourceItems.isNotEmpty()) {
                                    newExposedItems = expandMonthWindow(newCurrentIndex)
                                }
                            } else {
                                newCurrentItem = null
                                newIsSortingComplete = true
                                if (monthSourceItems.isNotEmpty()) {
                                    newExposedItems = exposeWholeMonth()
                                }
                            }
                        } else if (currentState.currentItem != null) {
                            // Current item was not deleted. Adjust index if needed.
                            // Count how many items *before* the current one were deleted.
                            val deletedBeforeCount = currentState.allMediaItems
                                .take(currentState.currentIndex)
                                .count { it.id in deletedIds }
                            newCurrentIndex = currentState.currentIndex - deletedBeforeCount
                        }

                        // Deletion while waiting for folder batches:
                        // currentItem is null, so the branches above
                        // do not adjust indices. Shift the waiting
                        // position by deletions at/before it, or the
                        // resolve would skip the true successor.
                        preExistingWaitingFromIndex?.let { waitingFrom ->
                            val deletedAtOrBeforeWaiting =
                                currentState.allMediaItems
                                    .take(waitingFrom + 1)
                                    .count { it.id in deletedIds }
                            if (deletedAtOrBeforeWaiting > 0) {
                                waitingFolderAdvanceFromIndex =
                                    waitingFrom - deletedAtOrBeforeWaiting
                                newCurrentIndex -= deletedAtOrBeforeWaiting
                            }
                        }
                        if (newPendingChanges.size != currentState.pendingChanges.size) {
                            pendingToPersist = newPendingChanges
                        }
                        currentState.copy(
                            allMediaItems = newExposedItems,
                            pendingChanges = newPendingChanges,
                            sessionSkippedMediaIds =
                                currentState.sessionSkippedMediaIds - deletedIds,
                            sessionReviewExcludedIds =
                                currentState.sessionReviewExcludedIds - deletedIds,
                            monthTotalCount = if (currentState.isMonthSession) {
                                monthSourceItems.size
                            } else {
                                currentState.monthTotalCount
                            },
                            monthDecidedCount = if (currentState.isMonthSession) {
                                monthDecidedIds.size
                            } else {
                                currentState.monthDecidedCount
                            },
                            currentItem = newCurrentItem,
                            currentIndex = newCurrentIndex,
                            isLoading = currentState.isLoading ||
                                waitingFolderAdvanceFromIndex != null,
                            isSortingComplete = newIsSortingComplete,
                            toDelete = summary.toDelete,
                            toKeep = summary.toKeep,
                            toConvert = summary.toConvert,
                            groupedMoves = summary.groupedMoves
                        )
                    }
                    preservedSkippedIds = preservedSkippedIds - deletedIds
                    preservedExcludedIds = preservedExcludedIds - deletedIds
                    val pendingSnapshot = pendingToPersist
                    when {
                        pendingSnapshot != null ->
                            persistMonthPending(pendingSnapshot)
                        cursorChanged -> persistMonthCursor()
                    }
                }
            }
        }
    }


    // ---- Month session helpers ----

    private fun monthKeyOrNull(): String? = MonthPendingCodec.pendingKey(
        _uiState.value.sessionMonth, _uiState.value.sessionUnknownDate
    )

    /**
     * Drops every piece of pre-reset in-memory state after a global
     * history reset (RR1): pending decisions, processed/decided sets
     * and skips are forgotten and the session restarts from its first
     * item, mirroring this swiper's own reset. Without this, a swiper
     * alive in the back stack under Settings would rewrite its whole
     * pre-reset pending set on the next decision (fresh token, so the
     * coordinator cannot tell) or apply it from the review. Applied-
     * away items stay removed (the reset does not bring files back)
     * and the month scope is kept, so later decisions persist scoped
     * as before. Idempotent and safe for the swiper's own reset,
     * whose manual clearing + re-init then publish the same clean
     * state. Returns true when a reset was accounted for. Called by
     * the epoch observer and synchronously at the top of the
     * decision/persist/apply paths, so ordering against the observer
     * coroutine can never let a pre-reset set through.
     */
    private fun dropPreResetStateIfNeeded(): Boolean {
        val epoch = MonthPendingPersist.resetEpoch.value
        if (epoch == lastSeenResetEpoch) return false
        lastSeenResetEpoch = epoch
        processedMediaIds = emptySet()
        sessionProcessedMediaIds.clear()
        monthDecidedIds.clear()
        monthPendingWrittenSequence.set(monthPendingDirtySequence.get())
        lastScheduledCursor = null
        lastScheduledCursorJob = null
        preservedSkippedIds = emptySet()
        preservedExcludedIds = emptySet()
        resumeApplyWasInProgress = false
        unresolvedApplyMarker = false
        intentionalExitStarted = true
        savedStateHandle["pendingChanges"] = null
        val monthKey = monthKeyOrNull()
        _uiState.update { current ->
            val searchList = if (monthSourceItems.isNotEmpty()) {
                monthSourceItems
            } else {
                current.allMediaItems
            }
            val first = searchList.firstOrNull()
            val summary = processSummaryLists(emptyList(), current.folderIdToNameMap)
            current.copy(
                pendingChanges = emptyList(),
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves,
                sessionSkippedMediaIds = emptySet(),
                isReviewingSkipped = false,
                skippedReviewVisitedIds = emptySet(),
                sessionReviewExcludedIds = emptySet(),
                showSummarySheet = false,
                showRedoMonthConfirm = false,
                showConfirmExitDialog = false,
                monthDecidedCount = if (current.isMonthSession) {
                    0
                } else {
                    current.monthDecidedCount
                },
                monthPersistFailed = MonthPendingPersist.isPersistFailed(monthKey),
                // While loading, the init publish step accounts for
                // the epoch instead of repositioning half-loaded state.
                allMediaItems = if (!current.isLoading && monthSourceItems.isNotEmpty()) {
                    expandMonthWindow(0)
                } else {
                    current.allMediaItems
                },
                currentItem = if (current.isLoading) current.currentItem else first,
                currentIndex = if (current.isLoading) current.currentIndex else 0,
                isSortingComplete = if (current.isLoading) {
                    current.isSortingComplete
                } else {
                    first == null
                },
                videoPlaybackPosition = 0L
            )
        }
        return true
    }

    /**
     * Completion missing validation (RR2): only the unexplained gap
     * — hand-off items neither decided, skipped nor applied away in
     * this session — may be newly marked missing, so an item the
     * user just deleted/moved never bans a future file reusing its
     * path. Every hand-off item that exists again is un-marked, so a
     * remounted card self-corrects. Returns how many gap items were
     * validated missing (the effective-total adjustment).
     */
    suspend fun validateCompletionMissing(): Int {
        val handOffIds = MonthSessionStore.snapshot?.items.orEmpty().map { it.id }
        if (handOffIds.isEmpty()) return 0
        val gapIds = handOffIds.filterTo(HashSet()) { id ->
            id !in monthDecidedIds &&
                id !in _uiState.value.sessionSkippedMediaIds &&
                id !in sessionRemovedItemIds
        }
        val validation = withContext(Dispatchers.IO) {
            MonthSessionStore.validateMissing(handOffIds, gapIds) { File(it).exists() }
        }
        MonthSessionStore.markMissing(validation.missingIds)
        MonthSessionStore.unmarkMissing(validation.presentIds)
        return validation.missingIds.size
    }

    /**
     * Full recompute of [monthDecidedIds] (init / apply / reset only):
     * distinct month-scope items applied this session, remembered
     * processed, or pending. The swipe path maintains the set with
     * deltas instead of recounting the whole month (R9).
     */
    private fun refreshMonthDecidedIds(pendingChanges: List<PendingChange>) {
        monthDecidedIds.clear()
        if (monthSourceItemIds.isEmpty()) return
        for (id in sessionProcessedMediaIds) {
            if (id in monthSourceItemIds) monthDecidedIds += id
        }
        if (_rememberProcessedMediaEnabled) {
            for (id in processedMediaIds) {
                if (id in monthSourceItemIds) monthDecidedIds += id
            }
        }
        for (change in pendingChanges) {
            if (change.item.id in monthSourceItemIds) monthDecidedIds += change.item.id
        }
    }

    /** Delta: [itemId] gained a pending decision. Idempotent. */
    private fun markMonthDecided(itemId: String) {
        if (itemId in monthScopeItemIds) monthDecidedIds += itemId
    }

    /**
     * Delta: the pending decision(s) for [itemId] were removed
     * (jump/revert). It stays decided only if already applied or
     * remembered processed. Idempotent.
     */
    private fun unmarkMonthDecidedIfNotProcessed(itemId: String) {
        val stillProcessed = itemId in sessionProcessedMediaIds ||
            (_rememberProcessedMediaEnabled && itemId in processedMediaIds)
        if (!stillProcessed) monthDecidedIds -= itemId
    }

    /** Durable cursor snapshot of the current month session. */
    private fun currentMonthResumeState(
        active: Boolean = true,
        stageOverride: MonthResumeStage? = null,
        applyInProgress: Boolean = unresolvedApplyMarker
    ): MonthResumeState? {
        val state = _uiState.value
        val monthKey = monthKeyOrNull() ?: return null
        val stage = stageOverride ?: when {
            state.showSummarySheet -> MonthResumeStage.REVIEW
            state.isSortingComplete -> MonthResumeStage.COMPLETE
            else -> MonthResumeStage.SWIPER
        }
        val index = state.currentIndex
        return MonthResumeState(
            monthKey = monthKey,
            filter = state.sessionFilter,
            stage = stage,
            currentItemId = state.currentItem?.id
                ?: monthSourceItems.getOrNull(index)?.id,
            nextItemId = monthSourceItems.getOrNull(index + 1)?.id,
            previousItemId = monthSourceItems.getOrNull(index - 1)?.id,
            currentIndex = index.coerceAtLeast(0),
            skippedIds = if (preservedSkippedIds.isEmpty()) {
                state.sessionSkippedMediaIds
            } else {
                state.sessionSkippedMediaIds + preservedSkippedIds
            },
            excludedIds = if (preservedExcludedIds.isEmpty()) {
                state.sessionReviewExcludedIds
            } else {
                state.sessionReviewExcludedIds + preservedExcludedIds
            },
            reviewingSkipped = state.isReviewingSkipped,
            applyInProgress = applyInProgress,
            active = active,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    /**
     * Persists pending decisions and the exact session cursor.
     *
     * Scoped merge (R1): pending records of the other media type are
     * preserved. Coalesced: rapid swipes/jumps collapse into one
     * DataStore edit; [flush] skips the delay for exit/lifecycle/
     * review/apply. When only the cursor moved and pending is not
     * dirty, the edit writes only the cursor instead of re-encoding
     * and re-merging the whole pending set. Runs on
     * MonthPendingPersist's application-lifetime scope with a
     * generation check inside the shared write lock, so ViewModel
     * destruction or a racing apply/redo/reset clear can neither lose
     * nor resurrect decisions. Failures set the shared persist-failed
     * flag instead of failing silently (S3).
     */
    private fun persistMonthPending(
        changes: List<PendingChange>,
        flush: Boolean = false,
        active: Boolean = true,
        stageOverride: MonthResumeStage? = null,
        pendingChanged: Boolean = true,
        applyInProgress: Boolean? = null,
        processedRemovalIds: Set<String> = emptySet(),
        scrubItemIds: Set<String> = emptySet()
    ): Job? {
        // A global reset landed while this session was in the back
        // stack (RR1): the set handed in is pre-reset, never write it.
        if (dropPreResetStateIfNeeded()) return null
        val monthKey = monthKeyOrNull() ?: return null
        val resumeState = currentMonthResumeState(
            active, stageOverride,
            applyInProgress ?: unresolvedApplyMarker
        ) ?: return null
        if (pendingChanged || processedRemovalIds.isNotEmpty()) {
            monthPendingDirtySequence.incrementAndGet()
        }
        val sequence = monthPendingDirtySequence.get()
        val writePending = sequence > monthPendingWrittenSequence.get()
        val dedupeKey = resumeState.copy(updatedAtMillis = 0L)
        if (!writePending && dedupeKey == lastScheduledCursor &&
            (!flush || lastScheduledCursorFlush ||
                lastScheduledCursorJob?.isCompleted == true)
        ) {
            return lastScheduledCursorJob
        }
        val scopeIds = monthScopeItemIds
        // Keyed by month (S2): coalescing cancels only this month's
        // previous not-yet-written persist, never another month's.
        val job = MonthPendingPersist.launch(monthKey) { token ->
            try {
                if (!flush) delay(MONTH_PERSIST_COALESCE_MS)
                val records = if (writePending) {
                    encodeMonthPending(changes, scopeIds)
                } else {
                    emptySet()
                }
                val wrote = MonthPendingPersist.withWriteLock {
                    if (!MonthPendingPersist.isCurrent(token)) {
                        false
                    } else {
                        if (writePending) {
                            preferencesRepository.saveMonthPendingAndResume(
                                monthKey, records, scopeIds, resumeState,
                                processedRemovalIds, scrubItemIds
                            )
                        } else {
                            preferencesRepository.saveMonthResume(resumeState)
                        }
                        true
                    }
                }
                if (wrote) {
                    if (writePending) {
                        monthPendingWrittenSequence.updateAndGet {
                            maxOf(it, sequence)
                        }
                    }
                    MonthPendingPersist.markPersistSucceeded(monthKey)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (lastScheduledCursor == dedupeKey) {
                    lastScheduledCursor = null
                    lastScheduledCursorJob = null
                }
                MonthPendingPersist.markPersistFailed(monthKey)
                Log.e(logTag, "Saving month session failed (${e.javaClass.simpleName})")
            }
        }
        lastScheduledCursor = dedupeKey
        lastScheduledCursorJob = job
        lastScheduledCursorFlush = flush
        return job
    }

    /** Cursor-only persist after navigation/review-stage changes. */
    private fun persistMonthCursor(
        flush: Boolean = false,
        active: Boolean = true,
        stageOverride: MonthResumeStage? = null,
        applyInProgress: Boolean? = null
    ): Job? = persistMonthPending(
        _uiState.value.pendingChanges,
        flush = flush,
        active = active,
        stageOverride = stageOverride,
        pendingChanged = false,
        applyInProgress = applyInProgress
    )

    /**
     * App backgrounded/stopped while in a month session: flush the
     * exact cursor + any dirty pending now, keeping the session
     * active so relaunch/reboot auto-resumes it. Mid-apply this is a
     * no-op: apply start already flushed REVIEW, and completion or
     * failure persists the final state (a lifecycle write racing the
     * apply clear could resurrect applied decisions).
     */
    fun flushMonthSessionForLifecycle() {
        if (intentionalExitStarted ||
            !_uiState.value.isMonthSession ||
            monthSourceItems.isEmpty() ||
            _uiState.value.isApplyingChanges || applyInProgress.get()
        ) return
        persistMonthCursor(flush = true)
    }

    /**
     * SavedState copy of pending decisions, folder sessions only. Month
     * sessions restore from DataStore, and a whole month of Parcelable
     * pending changes can exceed the saved-state Bundle limit (F2).
     */
    private fun savePendingToSavedState(changes: List<PendingChange>) {
        savedStateHandle["pendingChanges"] =
            if (_uiState.value.isMonthSession || changes.isEmpty()) null
            else ArrayList(changes)
    }

    /** Encodes pending decisions of in-scope items; call off-main. */
    private fun encodeMonthPending(
        changes: List<PendingChange>,
        scopeIds: Set<String>
    ): Set<String> = changes.mapNotNull { change ->
        val decoded: Triple<MonthPendingAction, String?, Long?> =
            when (val a = change.action) {
                is SwiperAction.Keep -> Triple(MonthPendingAction.KEEP, null, null)
                is SwiperAction.Delete -> Triple(MonthPendingAction.DELETE, null, null)
                is SwiperAction.Move -> Triple(MonthPendingAction.MOVE, a.targetFolderPath, null)
                is SwiperAction.Screenshot -> Triple(MonthPendingAction.SCREENSHOT, null, a.timestampMicros)
                is SwiperAction.ScreenshotAndDelete ->
                    Triple(MonthPendingAction.SCREENSHOT_DELETE, null, a.timestampMicros)
            }
        // Only decisions on items of this session are saved under it.
        if (change.item.id !in scopeIds) null
        else MonthPendingCodec.encode(
            MonthPendingRecord(
                change.item.id, decoded.first, decoded.second, decoded.third,
                change.timestamp
            )
        )
    }.toSet()

    /**
     * Serialized scoped clear of saved pending (apply/redo),
     * invalidating this month's in-flight persist first so it cannot
     * land after the clear and resurrect applied decisions. The
     * cursor is updated or removed in the same DataStore edit.
     */
    private suspend fun clearMonthPendingScoped(
        monthKey: String,
        resumeState: MonthResumeState? = null,
        clearResumeForMonth: Boolean = false,
        clearResumeFilter: MediaTypeFilter? = null,
        scrubItemIds: Set<String> = emptySet()
    ) {
        val scopeIds = monthScopeItemIds
        MonthPendingPersist.invalidate(monthKey)
        monthPendingWrittenSequence.set(monthPendingDirtySequence.get())
        lastScheduledCursor = null
        lastScheduledCursorJob = null
        try {
            MonthPendingPersist.withWriteLock {
                preferencesRepository.clearMonthPendingAndResume(
                    monthKey = monthKey,
                    scopeItemIds = scopeIds,
                    resumeState = resumeState,
                    clearResumeForMonth = clearResumeForMonth,
                    clearResumeFilter = clearResumeFilter,
                    scrubItemIds = scrubItemIds
                )
            }
            MonthPendingPersist.markPersistSucceeded(monthKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MonthPendingPersist.markPersistFailed(monthKey)
            throw e
        }
    }

    /** Rebuilds pending changes from saved records, filtered to items
     *  still in the month. Restored decisions are never applied here. */
    private fun restoreMonthPending(
        encodedRecords: Set<String>,
        monthItems: List<MediaItem>
    ): List<PendingChange> {
        val itemsById = monthItems.associateBy { it.id }
        val records = encodedRecords.mapNotNull { MonthPendingCodec.decode(it) }
        return MonthPendingCodec.filterToMonth(records, itemsById.keys).mapNotNull { record ->
            val item = itemsById[record.itemId] ?: return@mapNotNull null
            val action = when (record.action) {
                MonthPendingAction.KEEP -> SwiperAction.Keep(item)
                MonthPendingAction.DELETE -> SwiperAction.Delete(item)
                MonthPendingAction.MOVE ->
                    SwiperAction.Move(item, record.targetFolderPath ?: return@mapNotNull null)
                MonthPendingAction.SCREENSHOT ->
                    SwiperAction.Screenshot(item, record.screenshotTimestampMicros ?: -1L)
                MonthPendingAction.SCREENSHOT_DELETE ->
                    SwiperAction.ScreenshotAndDelete(item, record.screenshotTimestampMicros ?: -1L)
            }
            PendingChange(item, action, record.decidedAtMillis)
        }
    }

    /**
     * Grows the exposed month window to cover [focusIndex] with
     * prefetch. While the window end does not grow, returns the cached
     * list instance instead of copying the prefix on every decision
     * (R9); the cache is invalidated whenever the source changes.
     */
    private fun expandMonthWindow(focusIndex: Int): List<MediaItem> {
        monthWindowEnd = MonthPaging.expandedEnd(monthSourceItems.size, monthWindowEnd, focusIndex)
        if (monthWindowEnd == monthExposedEnd) return monthExposedItems
        monthExposedItems = MonthPaging.page(monthSourceItems, 0, monthWindowEnd)
        monthExposedEnd = monthWindowEnd
        return monthExposedItems
    }

    /** Exposes the whole month (completion: strip shows everything). */
    private fun exposeWholeMonth(): List<MediaItem> {
        monthWindowEnd = monthSourceItems.size
        monthExposedItems = monthSourceItems
        monthExposedEnd = monthWindowEnd
        return monthExposedItems
    }

    /** Clears every piece of per-session state; preferences/theme/target
     *  folders (driven by their own flows) are preserved. */
    private fun resetSessionState() {
        initializeJob?.cancel()
        initializeJob = null
        monthSourceItems = emptyList()
        monthWindowEnd = 0
        monthScopeItemIds = emptySet()
        monthSourceItemIds = emptySet()
        monthDecidedIds.clear()
        monthExposedItems = emptyList()
        monthExposedEnd = -1
        sessionRemovedItemIds = emptySet()
        sessionDeletedItemIds.clear()
        folderLoadComplete = true
        waitingFolderAdvanceFromIndex = null
        monthPendingWrittenSequence.set(monthPendingDirtySequence.get())
        lastScheduledCursor = null
        lastScheduledCursorJob = null
        preservedSkippedIds = emptySet()
        preservedExcludedIds = emptySet()
        resumeApplyWasInProgress = false
        unresolvedApplyMarker = false
        intentionalExitStarted = false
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
                isReviewingSkipped = false, skippedReviewVisitedIds = emptySet(),
                toKeep = emptyList(), toConvert = emptyList(), groupedMoves = emptyList(),
                sessionMonth = null, sessionUnknownDate = false,
                sessionFilter = MediaTypeFilter.ALL,
                sessionReviewExcludedIds = emptySet(),
                monthTotalCount = 0, monthDecidedCount = 0,
                showRedoMonthConfirm = false,
                monthPersistFailed = MonthPendingPersist.persistFailed.value
            )
        }
    }

    /**
     * Resolves a folder advance that reached the published prefix end
     * while batches were still loading. Returns true when the waiting
     * state was resolved (successor shown, or wrap/completion at the
     * now-known physical end); false while more items may still load.
     */
    private fun resolveWaitingFolderAdvance(
        items: List<MediaItem>,
        loadComplete: Boolean
    ): Boolean {
        val fromIndex = waitingFolderAdvanceFromIndex ?: return true
        val state = _uiState.value
        val pendingIds = state.pendingChanges.mapTo(HashSet()) { it.item.id }
        fun isDecided(id: String): Boolean =
            id in sessionProcessedMediaIds || id in pendingIds ||
                (_rememberProcessedMediaEnabled && id in processedMediaIds)
        fun isTraversable(index: Int): Boolean =
            items[index].id !in sessionRemovedItemIds &&
                items[index].id !in sessionDeletedItemIds

        var reviewingSkipped = state.isReviewingSkipped
        var visitedIds = state.skippedReviewVisitedIds
        var nextIndex = -1
        if (reviewingSkipped) {
            nextIndex = SwiperNavigation.nextSequentialMatchingIndex(
                itemCount = items.size,
                currentIndex = fromIndex
            ) { index ->
                val id = items[index].id
                id in state.sessionSkippedMediaIds &&
                    id !in visitedIds &&
                    id !in sessionRemovedItemIds &&
                    id !in sessionDeletedItemIds &&
                    !isDecided(id)
            }
            if (nextIndex > fromIndex) {
                visitedIds = visitedIds + items[nextIndex].id
            } else if (!loadComplete) {
                return false
            } else if (nextIndex >= 0) {
                visitedIds = visitedIds + items[nextIndex].id
            } else {
                reviewingSkipped = false
                visitedIds = emptySet()
            }
        }
        if (nextIndex < 0) {
            nextIndex = SwiperNavigation.nextSequentialIndex(
                itemCount = items.size,
                currentIndex = fromIndex,
                isTraversable = ::isTraversable
            ) { index ->
                val id = items[index].id
                id !in state.sessionSkippedMediaIds && !isDecided(id)
            }
            if (!loadComplete && (nextIndex < 0 || nextIndex <= fromIndex)) {
                return false
            }
        }
        waitingFolderAdvanceFromIndex = null
        val nextItem = items.getOrNull(nextIndex)
        val complete = nextItem == null
        val summary = if (complete) {
            processSummaryLists(state.pendingChanges, state.folderIdToNameMap)
        } else {
            null
        }
        _uiState.update { currentState ->
            currentState.copy(
                allMediaItems = items.toList(),
                isLoading = false,
                isReviewingSkipped = reviewingSkipped,
                skippedReviewVisitedIds = visitedIds,
                currentIndex = if (nextIndex >= 0) nextIndex else fromIndex,
                currentItem = nextItem,
                isSortingComplete = complete,
                showSummarySheet = complete &&
                    currentState.pendingChanges.isNotEmpty(),
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion =
                    hasPendingConversion(currentState.pendingChanges, nextItem?.id),
                toDelete = summary?.toDelete ?: currentState.toDelete,
                toKeep = summary?.toKeep ?: currentState.toKeep,
                toConvert = summary?.toConvert ?: currentState.toConvert,
                groupedMoves = summary?.groupedMoves ?: currentState.groupedMoves
            )
        }
        prewarmNextImages()
        return true
    }

    fun initializeMedia(sourceBucketIds: List<String>, forceReload: Boolean = false): Job? {
        // Month hand-off token check FIRST, before the already-loaded
        // early-return: a reused ViewModel handed a NEW month session
        // over the same bucketIds must not keep showing the old session.
        // Fail-safe on process death: saved token but store gone -> do
        // NOT fall back to loading whole folders (broader scope).
        val savedMonthToken: String? = savedStateHandle["monthSessionToken"]
        val storeSnapshot = MonthSessionStore.snapshot
        // bucketIds empty = fresh ViewModel restored after process death;
        // non-empty = same instance reused for a folder session, which is
        // a legitimate token change handled by the reset below. Retry of
        // the expired hand-off (same token, same buckets) must fail safe
        // again, not widen to whole folders (N8); different buckets are
        // a genuinely new session and clear the expired marker.
        val isExpiredRetry = savedMonthToken != null && storeSnapshot == null &&
            (this.bucketIds.isEmpty() ||
                (savedMonthToken == expiredMonthToken && sourceBucketIds == expiredBucketIds))
        if (isExpiredRetry) {
            expiredMonthToken = savedMonthToken
            expiredBucketIds = sourceBucketIds
            resetSessionState()
            this.bucketIds = sourceBucketIds
            _uiState.update {
                it.copy(isLoading = false, isSortingComplete = true, currentItem = null,
                    allMediaItems = emptyList(),
                    error = context.getString(R.string.failed_load_media_prefix, "session expired"))
            }
            // Process death inside the swiper: the hand-off items are
            // gone, but home can rebuild the exact session from the
            // durable resume cursor. Return there once instead of
            // stranding the user on this fail-safe error; if there is
            // no resumable session, home simply stays home. The error
            // remains as fallback if navigation cannot go up.
            if (!expiredAutoReturnEmitted) {
                expiredAutoReturnEmitted = true
                viewModelScope.launch {
                    _navigationEvent.tryEmit(NavigationEvent.NavigateUp)
                }
            }
            return null
        }
        expiredMonthToken = null
        expiredBucketIds = emptyList()
        expiredAutoReturnEmitted = false
        val tokenChanged = savedMonthToken != storeSnapshot?.token
        if (!forceReload && !tokenChanged && this.bucketIds == sourceBucketIds &&
            !_uiState.value.isLoading && _uiState.value.allMediaItems.isNotEmpty()
        ) return initializeJob
        // Capture live same-session state BEFORE reset/loading clears
        // it; only valid for an unchanged hand-off token.
        val liveState = _uiState.value
        val liveCurrentItemId = if (tokenChanged) null else liveState.currentItem?.id
        val livePending = if (tokenChanged) emptyList() else liveState.pendingChanges
        val liveSkipped = if (tokenChanged) emptySet() else liveState.sessionSkippedMediaIds
        val liveExcluded = if (tokenChanged) emptySet() else liveState.sessionReviewExcludedIds
        val liveReviewingSkipped = !tokenChanged && liveState.isReviewingSkipped
        val liveVisited = if (tokenChanged) emptySet() else liveState.skippedReviewVisitedIds
        val liveShowSummary = !tokenChanged && liveState.showSummarySheet
        intentionalExitStarted = false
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

        initializeJob = viewModelScope.launch {
            // Global-reset epoch at init start (RR1): if a reset lands
            // while this init is reading processed/pending, the month
            // publish below must not resurrect the pre-reset snapshot.
            val epochAtInitStart = MonthPendingPersist.resetEpoch.value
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

                if (storeSnapshot != null) {
                    // Month session: items come from the hand-off store
                    // (already loaded for the home month list). NO folder
                    // scan, NO getMediaFromBuckets, NO exists() checks:
                    // the first page is exposed immediately, in strict
                    // chronological order, starting at the first item
                    // that is neither processed nor pending nor skipped.
                    // Sort/restore/summary of a whole month is CPU work:
                    // compute on Default, publish state back on Main (R9).
                    val removedIds = sessionRemovedItemIds
                    val sessionProcessedSnapshot = sessionProcessedMediaIds.toSet()
                    val processedSnapshot = processedMediaIds
                    val currentPendingSnapshot = livePending
                    val skippedSnapshot = liveSkipped
                    val excludedSnapshot = liveExcluded
                    val reviewingSkippedSnapshot = liveReviewingSkipped
                    val visitedSnapshot = liveVisited
                    val currentItemSnapshot = liveCurrentItemId
                    val showSummarySnapshot = liveShowSummary
                    val folderNamesSnapshot = _uiState.value.folderIdToNameMap
                    // Wait for this month's in-flight persist from a
                    // previous instance (discard/exit) before reading,
                    // so stale records cannot resurrect (F1). Only
                    // this month's job (S2): another month's slow
                    // flush must not block or be cancelled by init.
                    MonthPendingCodec.pendingKey(
                        storeSnapshot.month, storeSnapshot.isUnknownDate
                    )?.let { key -> MonthPendingPersist.join(key) }
                    val init = withContext(Dispatchers.Default) {
                        val persistedRecords = MonthPendingCodec.pendingKey(
                            storeSnapshot.month, storeSnapshot.isUnknownDate
                        )?.let { key ->
                            preferencesRepository.monthPendingFlow.first()[key]
                        } ?: emptySet()
                        val monthItems = storeSnapshot.items
                            .filterNot { it.id in removedIds }
                            .sortedWith(MonthSessions.itemComparator())
                        val monthIds = monthItems.mapTo(HashSet()) { it.id }
                        // A pending record for an already-processed item is
                        // stale (applied before a crash cleared it): never
                        // restore it, or an applied decision could re-apply.
                        val alreadyDecidedIds = sessionProcessedSnapshot + processedSnapshot
                        val restoredPending = restoreMonthPending(persistedRecords, monthItems)
                            .filterNot { it.item.id in alreadyDecidedIds }
                        // Same-session re-init: in-memory pending wins over
                        // the persisted copy (which is written asynchronously).
                        val currentPending = currentPendingSnapshot
                            .filter { it.item.id in monthIds }
                        // Normalise conflicting families (legacy or
                        // failed-persist Keep+Delete): restored in
                        // timestamp order, then live in-memory wins.
                        val pending = normalizePendingChanges(
                            restoredPending, currentPending
                        )
                        val pendingIds = pending.map { it.item.id }.toSet()
                        val decidedIds = alreadyDecidedIds + pendingIds
                        val resumeKey = MonthPendingCodec.pendingKey(
                            storeSnapshot.month, storeSnapshot.isUnknownDate
                        )?.let { key ->
                            MonthResumeCodec.key(key, storeSnapshot.filter)
                        }
                        val savedResume = resumeKey?.let { key ->
                            preferencesRepository.monthResumeFlow.first()[key]
                        }
                        // Same-session re-init keeps the live cursor;
                        // a fresh process restores the durable one.
                        val sameSessionCursor = currentItemSnapshot != null &&
                            currentItemSnapshot in monthIds
                        val resolution = when {
                            sameSessionCursor -> {
                                val index = monthItems.indexOfFirst {
                                    it.id == currentItemSnapshot
                                }
                                val skipped = skippedSnapshot.filterTo(
                                    LinkedHashSet()
                                ) { it in monthIds && it !in decidedIds }
                                com.cleansweep.domain.session.MonthResumeResolution(
                                    index = index,
                                    stage = when {
                                        showSummarySnapshot &&
                                            pending.isNotEmpty() ->
                                            MonthResumeStage.REVIEW
                                        monthItems.all {
                                            it.id in decidedIds || it.id in skipped
                                        } -> MonthResumeStage.COMPLETE
                                        else -> MonthResumeStage.SWIPER
                                    },
                                    skippedIds = skipped,
                                    excludedIds = excludedSnapshot.filterTo(
                                        LinkedHashSet()
                                    ) { it in monthIds && it !in decidedIds },
                                    reviewingSkipped = reviewingSkippedSnapshot &&
                                        currentItemSnapshot in skipped,
                                    skippedReviewVisitedIds = visitedSnapshot
                                        .filterTo(LinkedHashSet()) {
                                            it in skipped
                                        }
                                )
                            }
                            savedResume != null -> MonthResumeCodec.resolve(
                                savedResume,
                                monthItems.map { it.id },
                                decidedIds,
                                pendingIds
                            )
                            else -> {
                                // Legacy (pending-only) session: derive
                                // stage from pending/processed. All
                                // decided with pending left means the
                                // user was at final review.
                                val firstIndex = MonthPaging.firstUndecidedIndex(
                                    monthItems, decidedIds
                                )
                                com.cleansweep.domain.session.MonthResumeResolution(
                                    index = firstIndex,
                                    stage = when {
                                        firstIndex >= 0 ->
                                            MonthResumeStage.SWIPER
                                        pending.isNotEmpty() ->
                                            MonthResumeStage.REVIEW
                                        else -> MonthResumeStage.COMPLETE
                                    },
                                    skippedIds = emptySet(),
                                    excludedIds = emptySet(),
                                    reviewingSkipped = false,
                                    skippedReviewVisitedIds = emptySet()
                                )
                            }
                        }
                        MonthInitResult(
                            items = monthItems,
                            scopeIds = monthIds,
                            pending = pending,
                            firstIndex = resolution.index,
                            windowEnd = MonthPaging.initialEnd(
                                monthItems.size, resolution.index
                            ),
                            summary = processSummaryLists(pending, folderNamesSnapshot),
                            stage = resolution.stage,
                            skippedIds = resolution.skippedIds,
                            excludedIds = resolution.excludedIds,
                            reviewingSkipped = resolution.reviewingSkipped,
                            skippedReviewVisitedIds =
                                resolution.skippedReviewVisitedIds,
                            savedResume = savedResume
                        )
                    }
                    // A global reset landed during this init (RR1):
                    // the snapshot above may hold pre-reset pending/
                    // processed; publish a clean session instead.
                    val resetDuringInit =
                        MonthPendingPersist.resetEpoch.value != epochAtInitStart
                    if (resetDuringInit) {
                        lastSeenResetEpoch = MonthPendingPersist.resetEpoch.value
                        processedMediaIds = emptySet()
                        sessionProcessedMediaIds.clear()
                    }
                    val effectivePending = if (resetDuringInit) {
                        emptyList()
                    } else {
                        init.pending
                    }
                    val effectiveFirstIndex = if (resetDuringInit) {
                        if (init.items.isEmpty()) -1 else 0
                    } else {
                        init.firstIndex
                    }
                    val effectiveSummary = if (resetDuringInit) {
                        processSummaryLists(
                            emptyList(), _uiState.value.folderIdToNameMap
                        )
                    } else {
                        init.summary
                    }
                    val effectiveStage = if (resetDuringInit) {
                        if (init.items.isEmpty()) MonthResumeStage.COMPLETE
                        else MonthResumeStage.SWIPER
                    } else {
                        init.stage
                    }
                    val effectiveSkipped = if (resetDuringInit) {
                        emptySet()
                    } else {
                        init.skippedIds
                    }
                    val effectiveExcluded = if (resetDuringInit) {
                        emptySet()
                    } else {
                        init.excludedIds
                    }
                    // Ids outside today's scope are preserved, not
                    // pruned, in case the volume/library returns.
                    preservedSkippedIds = if (resetDuringInit) {
                        emptySet()
                    } else {
                        (init.savedResume?.skippedIds ?: emptySet()) -
                            init.scopeIds
                    }
                    preservedExcludedIds = if (resetDuringInit) {
                        emptySet()
                    } else {
                        (init.savedResume?.excludedIds ?: emptySet()) -
                            init.scopeIds
                    }
                    resumeApplyWasInProgress = !resetDuringInit &&
                        init.savedResume?.applyInProgress == true &&
                        effectivePending.isNotEmpty()
                    unresolvedApplyMarker = resumeApplyWasInProgress
                    monthSourceItems = init.items
                    monthScopeItemIds = init.scopeIds
                    monthSourceItemIds = init.scopeIds
                    monthWindowEnd = if (resetDuringInit) {
                        MonthPaging.initialEnd(init.items.size, effectiveFirstIndex)
                    } else {
                        init.windowEnd
                    }
                    monthExposedEnd = -1
                    refreshMonthDecidedIds(effectivePending)
                    savePendingToSavedState(effectivePending)
                    val effectiveComplete = effectiveStage ==
                        MonthResumeStage.COMPLETE ||
                        (effectiveStage == MonthResumeStage.REVIEW &&
                            init.items.all { item ->
                                item.id in monthDecidedIds ||
                                    item.id in effectiveSkipped
                            })
                    val exposedItems = if (
                        effectiveFirstIndex < 0 || effectiveComplete
                    ) {
                        exposeWholeMonth()
                    } else {
                        expandMonthWindow(effectiveFirstIndex)
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            allMediaItems = exposedItems,
                            currentIndex = if (effectiveFirstIndex >= 0) {
                                effectiveFirstIndex
                            } else {
                                0
                            },
                            currentItem = if (effectiveComplete) {
                                null
                            } else {
                                init.items.getOrNull(effectiveFirstIndex)
                            },
                            isSortingComplete = effectiveComplete ||
                                effectiveFirstIndex < 0,
                            showSummarySheet =
                                effectiveStage == MonthResumeStage.REVIEW &&
                                    effectivePending.isNotEmpty(),
                            pendingChanges = effectivePending,
                            sessionSkippedMediaIds = effectiveSkipped,
                            isReviewingSkipped = !resetDuringInit &&
                                init.reviewingSkipped,
                            skippedReviewVisitedIds = if (resetDuringInit) {
                                emptySet()
                            } else {
                                init.skippedReviewVisitedIds
                            },
                            toDelete = effectiveSummary.toDelete,
                            toKeep = effectiveSummary.toKeep,
                            toConvert = effectiveSummary.toConvert,
                            groupedMoves = effectiveSummary.groupedMoves,
                            sessionMonth = storeSnapshot.month,
                            sessionUnknownDate = storeSnapshot.isUnknownDate,
                            sessionFilter = storeSnapshot.filter,
                            sessionReviewExcludedIds = effectiveExcluded,
                            monthTotalCount = init.items.size,
                            monthDecidedCount = monthDecidedIds.size,
                            // Per-month failure (RR3): visible on
                            // re-entry until this month writes OK.
                            monthPersistFailed = MonthPendingPersist.isPersistFailed(
                                MonthPendingCodec.pendingKey(
                                    storeSnapshot.month, storeSnapshot.isUnknownDate
                                )
                            ),
                            showRedoMonthConfirm = false,
                            videoPlaybackPosition = 0L,
                            videoPlaybackSpeed = _defaultVideoSpeed,
                            isCurrentItemPendingConversion = hasPendingConversion(
                                effectivePending,
                                init.items.getOrNull(effectiveFirstIndex)?.id
                            )
                        )
                    }
                    if (effectiveFirstIndex >= 0) prewarmNextImages()
                    if (resumeApplyWasInProgress) {
                        showToast(
                            context.getString(
                                R.string.apply_maybe_partially_completed
                            )
                        )
                    }
                    // Entering (manually or by auto-resume) makes this
                    // the active session: closing the app here must
                    // reopen exactly here. An empty month has no
                    // session to resume; clear its cursor instead.
                    if (init.items.isEmpty()) {
                        MonthPendingCodec.pendingKey(
                            storeSnapshot.month, storeSnapshot.isUnknownDate
                        )?.let { monthKey ->
                            MonthPendingPersist.launch(monthKey) { token ->
                                try {
                                    MonthPendingPersist.withWriteLock {
                                        if (MonthPendingPersist.isCurrent(token)) {
                                            preferencesRepository.clearMonthResume(
                                                monthKey, storeSnapshot.filter
                                            )
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    MonthPendingPersist.markPersistFailed(monthKey)
                                    Log.e(
                                        logTag,
                                        "Clearing empty month resume failed (${e.javaClass.simpleName})"
                                    )
                                }
                            }
                        }
                    } else if (!resetDuringInit) {
                        persistMonthCursor()
                    }
                    return@launch
                }

                // Folder session: batched folder loading. The
                // published list is a prefix until collection ends;
                // sequential wrap/completion must wait for the end.
                folderLoadComplete = false
                waitingFolderAdvanceFromIndex = null
                monthSourceItems = emptyList()
                monthWindowEnd = 0
                monthScopeItemIds = emptySet()
                monthSourceItemIds = emptySet()
                monthDecidedIds.clear()
                monthExposedItems = emptyList()
                monthExposedEnd = -1
                var initialItemFound = false
                val allItems = mutableListOf<MediaItem>()
                // Throttled UI publishing after the first item (R4):
                // every batch used to copy the whole accumulated list
                // into state and recompose the swiper (~78 emissions
                // for a 1.5k folder). Publish at most every 150ms,
                // sooner if the user is about to run out of published
                // items, and always flush the tail when loading ends.
                var publishedSize = 0
                var lastPublishMs = 0L

                mediaRepository.getMediaFromBuckets(bucketIds)
                    .onCompletion {
                        folderLoadComplete = true
                        if (!initialItemFound) {
                            _uiState.update {
                                it.copy(isLoading = false, isSortingComplete = true, currentItem = null, allMediaItems = allItems.toList(),
                                    sessionMonth = null, sessionUnknownDate = false,
                                    sessionFilter = MediaTypeFilter.ALL,
                                    sessionReviewExcludedIds = emptySet(),
                                    isReviewingSkipped = false,
                                    skippedReviewVisitedIds = emptySet(),
                                    showSummarySheet = false,
                                    monthTotalCount = 0, monthDecidedCount = 0)
                            }
                        }
                    }
                    .collect { rawBatch ->
                        val unindexedInBatch = rawBatch.filter { it.uri.scheme == "file" }.map { it.id }
                        if (unindexedInBatch.isNotEmpty()) {
                            unindexedFileCounter.addAndGet(unindexedInBatch.size)
                            queueThumbnailPrewarm(unindexedInBatch)
                        }

                        // External deletions during streaming must
                        // not be resurrected by later publishes, and
                        // indices must stay in filtered-list space.
                        if (sessionDeletedItemIds.isNotEmpty()) {
                            allItems.removeAll {
                                it.id in sessionDeletedItemIds
                            }
                        }
                        allItems.addAll(
                            rawBatch.filterNot {
                                it.id in sessionDeletedItemIds
                            }
                        )

                        if (waitingFolderAdvanceFromIndex != null) {
                            if (resolveWaitingFolderAdvance(
                                    allItems, loadComplete = false
                                )
                            ) {
                                publishedSize = allItems.size
                                lastPublishMs = System.currentTimeMillis()
                            } else {
                                // Still waiting: publish the growing
                                // strip, keep loading state/current null.
                                publishedSize = allItems.size
                                _uiState.update {
                                    it.copy(allMediaItems = allItems.toList())
                                }
                            }
                        } else if (!initialItemFound) {
                            val allProcessedIds = sessionProcessedMediaIds + processedMediaIds + _uiState.value.sessionSkippedMediaIds
                            val firstUnprocessedIndex = allItems.indexOfFirst { it.id !in allProcessedIds }
                            if (firstUnprocessedIndex != -1) {
                                initialItemFound = true
                                publishedSize = allItems.size
                                lastPublishMs = System.currentTimeMillis()
                                _uiState.update {
                                    it.copy(
                                        allMediaItems = allItems.toList(),
                                        isLoading = false,
                                        currentIndex = firstUnprocessedIndex,
                                        currentItem = allItems[firstUnprocessedIndex],
                                        videoPlaybackPosition = 0L,
                                        videoPlaybackSpeed = _defaultVideoSpeed,
                                        isCurrentItemPendingConversion = false,
                                        sessionMonth = null, sessionUnknownDate = false,
                                        sessionFilter = MediaTypeFilter.ALL,
                                        sessionReviewExcludedIds = emptySet(),
                                        monthTotalCount = 0, monthDecidedCount = 0
                                    )
                                }
                                prewarmNextImages()
                            }
                        } else {
                            val nowMs = System.currentTimeMillis()
                            val runningOut = _uiState.value.currentIndex >= publishedSize - 5
                            if (runningOut || nowMs - lastPublishMs >= 150L) {
                                publishedSize = allItems.size
                                lastPublishMs = nowMs
                                _uiState.update { it.copy(allMediaItems = allItems.toList()) }
                            }
                        }
                    }

                folderLoadComplete = true
                if (waitingFolderAdvanceFromIndex != null) {
                    resolveWaitingFolderAdvance(allItems, loadComplete = true)
                } else if (initialItemFound && publishedSize != allItems.size) {
                    // Flush the throttled tail (R4): the last batches
                    // may have been accumulated without publishing.
                    _uiState.update { it.copy(allMediaItems = allItems.toList()) }
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                waitingFolderAdvanceFromIndex = null
                folderLoadComplete = true
                val errorMessage = context.getString(R.string.failed_load_media_prefix, e.message)
                _uiState.update { it.copy(isLoading = false, error = errorMessage) }
            }
        }
        // Returned so redo/reset/forget can hold their anti-double-tap
        // guard until the re-init actually completes (R14).
        return initializeJob
    }

    /**
     * Summary lists in ONE pass over [changes] (R3/R11: was 4 filters
     * + groupBy). Same membership and order as before, including
     * ScreenshotAndDelete appearing in both delete and convert, and
     * move groups sorted by folder name. Callers on the swipe path
     * no longer call this per decision at all (see processAndAdvance):
     * the lists are rebuilt when the sheet opens or completes.
     */
    private fun processSummaryLists(changes: List<PendingChange>, folderIdToNameMap: Map<String, String>): SummaryLists {
        val toDelete = mutableListOf<PendingChange>()
        val toKeep = mutableListOf<PendingChange>()
        val toConvert = mutableListOf<PendingChange>()
        val movesByFolder = LinkedHashMap<String, MutableList<PendingChange>>()
        for (change in changes) {
            when (val action = change.action) {
                is SwiperAction.Delete -> toDelete += change
                is SwiperAction.Keep -> toKeep += change
                is SwiperAction.Screenshot -> toConvert += change
                is SwiperAction.ScreenshotAndDelete -> {
                    toDelete += change
                    toConvert += change
                }
                is SwiperAction.Move ->
                    movesByFolder.getOrPut(action.targetFolderPath) { mutableListOf() } += change
            }
        }
        val groupedMoves = movesByFolder
            .map { (folderId, group) -> folderId to group.toList() }
            .sortedBy { (folderId, _) -> folderIdToNameMap[folderId]?.lowercase() ?: folderId }

        return SummaryLists(toDelete, toKeep, toConvert, groupedMoves)
    }

    private fun SwiperAction.decisionKind(): SwiperDecisionKind = when (this) {
        is SwiperAction.Keep -> SwiperDecisionKind.KEEP
        is SwiperAction.Delete -> SwiperDecisionKind.DELETE
        is SwiperAction.Move -> SwiperDecisionKind.MOVE
        is SwiperAction.Screenshot -> SwiperDecisionKind.SCREENSHOT
        is SwiperAction.ScreenshotAndDelete -> SwiperDecisionKind.SCREENSHOT_DELETE
    }

    private fun SwiperAction.isExactDecision(other: SwiperAction): Boolean = when {
        this is SwiperAction.Keep && other is SwiperAction.Keep -> true
        this is SwiperAction.Delete && other is SwiperAction.Delete -> true
        this is SwiperAction.Move && other is SwiperAction.Move ->
            targetFolderPath == other.targetFolderPath
        this is SwiperAction.Screenshot && other is SwiperAction.Screenshot ->
            timestampMicros == other.timestampMicros
        this is SwiperAction.ScreenshotAndDelete &&
            other is SwiperAction.ScreenshotAndDelete ->
            timestampMicros == other.timestampMicros
        else -> false
    }

    /**
     * Applies one explicit decision to [pendingChanges]. Revisiting an
     * item never calls this. An exact repeat returns the original list
     * (same timestamp/order); a different verdict replaces only the
     * conflicting decision family for that item, per
     * [SwiperDecisionMerge]. Duplicate kinds left by an older build are
     * normalised to their latest record while merging.
     */
    private fun mergePendingDecision(
        pendingChanges: List<PendingChange>,
        change: PendingChange
    ): List<PendingChange> {
        val existingForItem = pendingChanges.filter { it.item.id == change.item.id }
        val exactExisting = existingForItem
            .filter { it.action.isExactDecision(change.action) }
            .maxByOrNull { it.timestamp }
        if (exactExisting != null) {
            // Exact repeat: keep the original record, but still
            // normalise away conflicting duplicates (restored
            // Keep+Delete must not let Delete win in apply).
            val retainedKinds = SwiperDecisionMerge.retainedExistingKinds(
                existingForItem.map { it.action.decisionKind() },
                change.action.decisionKind()
            ).toSet()
            val latestRetainedByKind = existingForItem
                .filter { it.action.decisionKind() in retainedKinds }
                .groupBy { it.action.decisionKind() }
                .values
                .map { duplicates -> duplicates.maxBy { it.timestamp } }
                .toSet()
            val retained = latestRetainedByKind + exactExisting
            val normalized = pendingChanges.filter { existing ->
                existing.item.id != change.item.id ||
                    existing in retained
            }
            return if (normalized.size == pendingChanges.size) {
                pendingChanges
            } else {
                normalized
            }
        }
        val retainedKinds = SwiperDecisionMerge.retainedExistingKinds(
            existingForItem.map { it.action.decisionKind() },
            change.action.decisionKind()
        ).toSet()
        val latestRetainedByKind = existingForItem
            .filter { it.action.decisionKind() in retainedKinds }
            .groupBy { it.action.decisionKind() }
            .values
            .map { duplicates -> duplicates.maxBy { it.timestamp } }
            .toSet()
        return pendingChanges.filter { existing ->
            existing.item.id != change.item.id || existing in latestRetainedByKind
        } + change
    }

    /**
     * Folds restored then live pending through [mergePendingDecision]
     * so conflicting families collapse to the latest verdict, with
     * live in-memory state winning over a stale persisted copy.
     */
    private fun normalizePendingChanges(
        restored: List<PendingChange>,
        live: List<PendingChange>
    ): List<PendingChange> {
        // Group by item first: folding over the whole list per record
        // is O(n^2) for a large month. Per item only a few decision
        // families exist; live folds last so it wins over restored.
        val byItem = LinkedHashMap<
            String, MutableList<Pair<PendingChange, Boolean>>
        >()
        for (change in restored) {
            byItem.getOrPut(change.item.id) { mutableListOf() } +=
                change to false
        }
        for (change in live) {
            byItem.getOrPut(change.item.id) { mutableListOf() } +=
                change to true
        }
        val result = mutableListOf<PendingChange>()
        for ((_, tagged) in byItem) {
            var itemResult: List<PendingChange> = emptyList()
            val ordered = tagged.filter { !it.second }
                .sortedBy { it.first.timestamp } +
                tagged.filter { it.second }
                    .sortedBy { it.first.timestamp }
            for ((change, _) in ordered) {
                itemResult = mergePendingDecision(itemResult, change)
            }
            result += itemResult
        }
        return result.sortedBy { it.timestamp }
    }

    private fun hasPendingConversion(
        pendingChanges: List<PendingChange>,
        itemId: String?
    ): Boolean = itemId != null && pendingChanges.any {
        it.item.id == itemId &&
            (it.action is SwiperAction.Screenshot ||
                it.action is SwiperAction.ScreenshotAndDelete)
    }

    private fun processAndAdvance(change: PendingChange? = null, skipCurrent: Boolean = false, expectedItemId: String? = null) {
        if (_uiState.value.isApplyingChanges) return
        // Global reset while in the back stack (RR1): restart clean
        // first; a decision aimed at the pre-reset current item then
        // fails the stale-item check below instead of resurrecting
        // the pre-reset pending set.
        dropPreResetStateIfNeeded()
        // No preload of the item just decided (R7: it was enqueued on
        // every swipe for a card already decoded at card size), and
        // prewarm runs AFTER the state update below so it scans from
        // the new current item with the decided set already updated.

        // Synchronous atomic update (was viewModelScope.launch): two rapid
        // swipes captured the same currentItem and both appended a decision,
        // advancing twice and skipping an unseen file. Now the first swipe
        // advances currentItem immediately, so the second swipe's change no
        // longer matches currentItem and is rejected below.
        var pendingToPersist: List<PendingChange>? = null
        var processedRemovalIds: Set<String> = emptySet()
        var processedItem = false
        var effectiveChangeOuter: PendingChange? = null
        _uiState.update { currentState ->
                pendingToPersist = null
                effectiveChangeOuter = null
                processedRemovalIds = emptySet()
                processedItem = false
                val itemToProcess = currentState.currentItem ?: return@update currentState
                if (expectedItemId != null && expectedItemId != itemToProcess.id) {
                    return@update currentState
                }
                if (change != null && change.item.id != itemToProcess.id) {
                    Log.w(logTag, "Ignoring stale swipe decision for [redacted]; current is [redacted]")
                    return@update currentState
                }
                // Step 1: Determine new lists of changes and skips.
                // Revisiting a decided item and swiping/buttoning the
                // same verdict again is an exact repeat: advance, but
                // keep the original pending record. A different
                // explicit verdict replaces the conflicting family.
                // Skip on an already decided/processed item is only
                // navigation forward; it must not turn that item into
                // "not done" or add a contradictory skip badge.
                // An applied-away item must never gain a new pending
                // decision: its path may already belong to another
                // file. Deciding/skipping it is navigation only.
                val effectiveChange = change?.takeUnless {
                    it.item.id in sessionRemovedItemIds
                }
                effectiveChangeOuter = effectiveChange
                val newPendingChanges = if (effectiveChange != null) {
                    mergePendingDecision(currentState.pendingChanges, effectiveChange)
                } else {
                    currentState.pendingChanges
                }
                val currentAlreadyDecided =
                    currentState.pendingChanges.any { it.item.id == itemToProcess.id } ||
                        itemToProcess.id in sessionProcessedMediaIds ||
                        (_rememberProcessedMediaEnabled &&
                            itemToProcess.id in processedMediaIds)
                val newSkippedIds = when {
                    effectiveChange != null ->
                        if (itemToProcess.id in currentState.sessionSkippedMediaIds) {
                            currentState.sessionSkippedMediaIds - itemToProcess.id
                        } else {
                            currentState.sessionSkippedMediaIds
                        }
                    skipCurrent && !currentAlreadyDecided ->
                        currentState.sessionSkippedMediaIds + itemToProcess.id
                    else -> currentState.sessionSkippedMediaIds
                }

                savePendingToSavedState(newPendingChanges)
                if (effectiveChange != null) {
                    markMonthDecided(effectiveChange.item.id)
                    // Re-deciding an applied item consciously reopens
                    // it: remove processed marks so the new pending
                    // decision survives exit/death and home counts it.
                    if (effectiveChange.item.id in sessionProcessedMediaIds ||
                        (_rememberProcessedMediaEnabled &&
                            effectiveChange.item.id in processedMediaIds)
                    ) {
                        sessionProcessedMediaIds -= effectiveChange.item.id
                        processedMediaIds = processedMediaIds - effectiveChange.item.id
                        processedRemovalIds = setOf(effectiveChange.item.id)
                    }
                }
                processedItem = true

                // Step 2: Find the next item to display. Forward
                // progression is strictly sequential from the user's
                // current position: deciding item 80 after going back
                // from 90 continues at 81, then 82, even when those
                // items are already decided. It never jumps back to
                // the furthest point or skips to the next undecided
                // item. Only at the physical end does it wrap to the
                // first remaining undecided item; decided/skipped-only
                // tails therefore terminate in review/completion.
                // Month sessions search the full source, not just the
                // exposed window, so paging can never fake completion.
                val searchList = if (monthSourceItems.isNotEmpty()) {
                    monthSourceItems
                } else {
                    currentState.allMediaItems
                }
                // Month decided ids already include pending; only a
                // folder session needs the pending-id set built here.
                // Built lazily: sequential advance only needs it at
                // the physical end / in skipped review, not per swipe.
                val pendingIds: Set<String> by lazy {
                    if (monthSourceItems.isNotEmpty()) {
                        emptySet()
                    } else {
                        newPendingChanges.mapTo(HashSet()) { it.item.id }
                    }
                }
                fun isDecided(id: String): Boolean =
                    if (monthSourceItems.isNotEmpty()) {
                        id in monthDecidedIds
                    } else {
                        id in sessionProcessedMediaIds || id in pendingIds ||
                            (_rememberProcessedMediaEnabled && id in processedMediaIds)
                    }

                // During an explicit skipped-review pass, advance
                // sequentially to the next not-yet-visited skipped
                // item after the current position, wrapping only at
                // the end. The skipped set is not cleared up front,
                // so leaving the pass by thumbnail navigation cannot
                // silently un-skip the rest. After the pass, normal
                // sequential progression resumes from here.
                var reviewingSkipped = currentState.isReviewingSkipped
                var skippedReviewVisitedIds = if (reviewingSkipped) {
                    currentState.skippedReviewVisitedIds + itemToProcess.id
                } else {
                    emptySet()
                }
                var nextIndexInList = -1
                if (reviewingSkipped) {
                    nextIndexInList =
                        SwiperNavigation.nextSequentialMatchingIndex(
                            itemCount = searchList.size,
                            currentIndex = currentState.currentIndex
                        ) { index ->
                            val id = searchList[index].id
                            id in newSkippedIds &&
                                id !in skippedReviewVisitedIds &&
                                id !in sessionRemovedItemIds &&
                                !isDecided(id)
                        }
                    if (nextIndexInList >= 0) {
                        skippedReviewVisitedIds =
                            skippedReviewVisitedIds + searchList[nextIndexInList].id
                    } else {
                        reviewingSkipped = false
                        skippedReviewVisitedIds = emptySet()
                    }
                }
                if (nextIndexInList < 0) {
                    nextIndexInList = SwiperNavigation.nextSequentialIndex(
                        itemCount = searchList.size,
                        currentIndex = currentState.currentIndex,
                        isTraversable = { index ->
                            searchList[index].id !in sessionRemovedItemIds
                        }
                    ) { index ->
                        val id = searchList[index].id
                        id !in newSkippedIds && !isDecided(id)
                    }
                }

                // Folder prefix end is not the physical end while
                // batches are still loading: a wrap/completion here
                // would be premature. Record the decision, show
                // loading, and let the next batch resolve the exact
                // sequential successor (see resolveWaitingFolderAdvance).
                val waitingForFolder = monthSourceItems.isEmpty() &&
                    !folderLoadComplete &&
                    (nextIndexInList < 0 ||
                        nextIndexInList <= currentState.currentIndex)
                if (waitingForFolder) {
                    waitingFolderAdvanceFromIndex = currentState.currentIndex
                    if (reviewingSkipped && nextIndexInList >= 0) {
                        // The wrapped skipped target is not visited
                        // yet: more skipped items may still load.
                        skippedReviewVisitedIds =
                            skippedReviewVisitedIds -
                                searchList[nextIndexInList].id
                    }
                }

                val nextItem: MediaItem?
                val nextIndex: Int
                val isSortingComplete: Boolean

                if (waitingForFolder) {
                    nextIndex = currentState.currentIndex
                    nextItem = null
                    isSortingComplete = false
                } else if (nextIndexInList != -1) {
                    nextIndex = nextIndexInList
                    nextItem = searchList.getOrNull(nextIndex)
                    isSortingComplete = nextItem == null
                } else {
                    nextIndex = currentState.currentIndex // Keep index, but item becomes null
                    nextItem = null
                    isSortingComplete = true
                }
                val exposedItems = if (monthSourceItems.isNotEmpty()) {
                    // At completion expose the whole month for the strip.
                    if (isSortingComplete) exposeWholeMonth()
                    else expandMonthWindow(nextIndex)
                } else {
                    currentState.allMediaItems
                }
                if (newPendingChanges != currentState.pendingChanges) {
                    pendingToPersist = newPendingChanges
                }

                // Step 3: Summary lists only when the sheet is about
                // to show (completion) or is already open (R3/R11):
                // rebuilding them on every swipe was O(pending) work
                // on the main thread for lists nobody was looking at.
                // showSummarySheet() rebuilds them on open, so the
                // stale lists kept here are never displayed.
                val summary = if (isSortingComplete || currentState.showSummarySheet) {
                    processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)
                } else {
                    null
                }

                // Step 4: Return the new, fully-formed state
                currentState.copy(
                    allMediaItems = exposedItems,
                    pendingChanges = newPendingChanges,
                    monthDecidedCount = if (currentState.isMonthSession) {
                        monthDecidedIds.size
                    } else {
                        currentState.monthDecidedCount
                    },
                    sessionSkippedMediaIds = newSkippedIds,
                    sessionReviewExcludedIds = if (effectiveChange != null &&
                        itemToProcess.id in currentState.sessionReviewExcludedIds
                    ) {
                        currentState.sessionReviewExcludedIds - itemToProcess.id
                    } else {
                        currentState.sessionReviewExcludedIds
                    },
                    isReviewingSkipped = reviewingSkipped,
                    skippedReviewVisitedIds = skippedReviewVisitedIds,
                    currentIndex = nextIndex,
                    currentItem = nextItem,
                    isLoading = waitingForFolder,
                    isSortingComplete = isSortingComplete,
                    showSummarySheet = isSortingComplete && newPendingChanges.isNotEmpty(),
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion =
                        hasPendingConversion(newPendingChanges, nextItem?.id),
                    toDelete = summary?.toDelete ?: currentState.toDelete,
                    toKeep = summary?.toKeep ?: currentState.toKeep,
                    toConvert = summary?.toConvert ?: currentState.toConvert,
                    groupedMoves = summary?.groupedMoves ?: currentState.groupedMoves
                )
        }
        if (processedItem) intentionalExitStarted = false
        if (processedItem && _uiState.value.isMonthSession) {
            // Decision, skip and exact-repeat navigation all move the
            // durable cursor; pending is rewritten only when it changed
            // (or a processed mark must be removed atomically).
            persistMonthPending(
                pendingToPersist ?: _uiState.value.pendingChanges,
                flush = _uiState.value.showSummarySheet,
                pendingChanged = pendingToPersist != null,
                processedRemovalIds = processedRemovalIds
            )
        } else if (processedRemovalIds.isNotEmpty()) {
            viewModelScope.launch {
                preferencesRepository.removeProcessedMediaPaths(processedRemovalIds)
            }
        }
        effectiveChangeOuter?.let { appliedChange ->
            preservedSkippedIds = preservedSkippedIds - appliedChange.item.id
            preservedExcludedIds = preservedExcludedIds - appliedChange.item.id
        }
        prewarmNextImages()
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
     * Makes the item at [index] in [SwiperUiState.allMediaItems] the
     * current one. This is navigation only: pending decisions, skips,
     * decided counts and saved pending state are preserved exactly, so
     * revisiting an already-decided photo and leaving without a new
     * swipe/button verdict keeps it decided as before. Only an explicit
     * new decision replaces it; explicit Undo is [revertLastChange] /
     * [revertChange]. No-op while changes are being applied or when
     * [index] is out of range.
     */
    fun jumpToIndex(index: Int) {
        val state = _uiState.value
        if (state.isApplyingChanges || index !in state.allMediaItems.indices) return
        var jumped = false
        _uiState.update { currentState ->
            jumped = false
            // Re-check inside the atomic update: state may have moved on
            // between the guard above and here.
            if (currentState.isApplyingChanges || index !in currentState.allMediaItems.indices) {
                return@update currentState
            }
            // Applied-away thumbnails stay in the strip for context
            // but their file is gone: redirect to the next existing
            // item sequentially instead of showing a stale card.
            val searchList = if (monthSourceItems.isNotEmpty()) {
                monthSourceItems
            } else {
                currentState.allMediaItems
            }
            val effectiveIndex = if (
                searchList.getOrNull(index)?.id in sessionRemovedItemIds
            ) {
                val pendingIds = currentState.pendingChanges
                    .mapTo(HashSet()) { it.item.id }
                SwiperNavigation.nextSequentialIndex(
                    itemCount = searchList.size,
                    currentIndex = index - 1,
                    isTraversable = { candidate ->
                        searchList[candidate].id !in sessionRemovedItemIds
                    }
                ) { candidate ->
                    val id = searchList[candidate].id
                    id !in currentState.sessionSkippedMediaIds &&
                        id !in pendingIds &&
                        id !in monthDecidedIds &&
                        id !in sessionProcessedMediaIds &&
                        !(_rememberProcessedMediaEnabled &&
                            id in processedMediaIds)
                }
            } else {
                index
            }
            if (effectiveIndex !in searchList.indices) {
                return@update currentState
            }
            val targetItem = searchList[effectiveIndex]
            if (currentState.currentIndex == effectiveIndex &&
                currentState.currentItem?.id == targetItem.id &&
                !currentState.isSortingComplete &&
                !currentState.showSummarySheet &&
                !currentState.isReviewingSkipped
            ) {
                return@update currentState
            }
            jumped = true
            currentState.copy(
                allMediaItems = if (monthSourceItems.isNotEmpty()) {
                    expandMonthWindow(effectiveIndex)
                } else {
                    currentState.allMediaItems
                },
                // pendingChanges, sessionSkippedMediaIds and
                // monthDecidedCount intentionally untouched.
                isReviewingSkipped = false,
                skippedReviewVisitedIds = emptySet(),
                currentIndex = effectiveIndex,
                currentItem = targetItem,
                isSortingComplete = false,
                showSummarySheet = false,
                error = null,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion =
                    hasPendingConversion(currentState.pendingChanges, targetItem.id)
            )
        }
        if (jumped) {
            waitingFolderAdvanceFromIndex = null
            intentionalExitStarted = false
            persistMonthCursor()
            prewarmNextImages()
        }
    }

    fun handleSwipeDown() {
        // Capture the swiped item NOW (R3): resolving the configured
        // action is asynchronous and the card springs back immediately,
        // so the user may already have decided the next item when the
        // action runs. Move/skip are discarded if the item changed;
        // share/open act on the captured item, never the new current.
        val swipedItem = _uiState.value.currentItem ?: return
        viewModelScope.launch {
            when (swipeDownAction.first()) {
                SwipeDownAction.NONE -> { /* Do nothing */ }
                SwipeDownAction.MOVE_TO_EDIT -> moveToEditFolderFor(swipedItem)
                SwipeDownAction.SKIP_ITEM ->
                    processAndAdvance(skipCurrent = true, expectedItemId = swipedItem.id)
                SwipeDownAction.ADD_TARGET_FOLDER -> {
                    // The dialog is modal, so the item cannot change
                    // while it is open; only refuse to open it for an
                    // item that is no longer current.
                    if (_uiState.value.currentItem?.id == swipedItem.id) {
                        showAddTargetFolderDialog()
                    }
                }
                SwipeDownAction.SHARE -> shareItem(swipedItem)
                SwipeDownAction.OPEN_WITH -> openItem(swipedItem)
            }
        }
    }

    fun handleSkip() {
        val itemId = _uiState.value.currentItem?.id ?: return
        processAndAdvance(skipCurrent = true, expectedItemId = itemId)
    }

    fun moveToFolder(folderPath: String) {
        val currentItem = _uiState.value.currentItem ?: return
        moveToFolderFor(currentItem, folderPath)
    }

    /** Move decision for a captured item; discarded if it is no longer current. */
    private fun moveToFolderFor(item: MediaItem, folderPath: String) {
        val change = PendingChange(item, SwiperAction.Move(item, folderPath))
        processAndAdvance(change, expectedItemId = item.id)
    }

    fun addScreenshotChange(timestampMicros: Long) {
        if (_uiState.value.isApplyingChanges) return
        viewModelScope.launch {
            val currentItem = _uiState.value.currentItem ?: return@launch
            if (!currentItem.isVideo || _uiState.value.isCurrentItemPendingConversion) return@launch
            if (currentItem.id in sessionRemovedItemIds) return@launch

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
                // Just add the change without advancing. Re-deciding
                // an applied item removes its processed mark, exactly
                // like processAndAdvance, or restore would discard
                // this screenshot decision as stale.
                markMonthDecided(change.item.id)
                val screenshotRemovalIds = if (
                    change.item.id in sessionProcessedMediaIds ||
                    (_rememberProcessedMediaEnabled &&
                        change.item.id in processedMediaIds)
                ) {
                    sessionProcessedMediaIds -= change.item.id
                    processedMediaIds = processedMediaIds - change.item.id
                    setOf(change.item.id)
                } else {
                    emptySet()
                }
                _uiState.update { currentState ->
                    val newChanges = mergePendingDecision(
                        currentState.pendingChanges, change
                    )
                    // Summary lists rebuilt on sheet open (R3); no
                    // preload of the just-decided item either (R7).
                    currentState.copy(
                        pendingChanges = newChanges,
                        sessionSkippedMediaIds =
                            if (change.item.id in currentState.sessionSkippedMediaIds) {
                                currentState.sessionSkippedMediaIds - change.item.id
                            } else {
                                currentState.sessionSkippedMediaIds
                            },
                        sessionReviewExcludedIds =
                            if (change.item.id in currentState.sessionReviewExcludedIds) {
                                currentState.sessionReviewExcludedIds - change.item.id
                            } else {
                                currentState.sessionReviewExcludedIds
                            },
                        monthDecidedCount = if (currentState.isMonthSession) {
                            monthDecidedIds.size
                        } else {
                            currentState.monthDecidedCount
                        },
                        isCurrentItemPendingConversion = true,
                        toastMessage = context.getString(R.string.added_screenshot_toast)
                    ).also {
                        savePendingToSavedState(newChanges)
                    }
                }
                preservedSkippedIds = preservedSkippedIds - change.item.id
                preservedExcludedIds = preservedExcludedIds - change.item.id
                if (_uiState.value.isMonthSession) {
                    persistMonthPending(
                        _uiState.value.pendingChanges,
                        processedRemovalIds = screenshotRemovalIds
                    )
                } else if (screenshotRemovalIds.isNotEmpty()) {
                    preferencesRepository.removeProcessedMediaPaths(
                        screenshotRemovalIds
                    )
                }
            }
            dismissMediaItemMenu()
        }
    }

    fun moveToEditFolder() {
        val currentItem = _uiState.value.currentItem ?: return
        moveToEditFolderFor(currentItem)
    }

    private fun moveToEditFolderFor(currentItem: MediaItem) {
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

                // Captured item + expectedItemId guard: if the user
                // already decided another item during the IO above,
                // the move is discarded instead of landing on it (R3).
                moveToFolderFor(currentItem, toEditPath)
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
        // Global reset while in the back stack (RR1): the pending set
        // is pre-reset and must never be applied.
        if (dropPreResetStateIfNeeded()) return
        if (!applyInProgress.compareAndSet(false, true)) {
            Log.w(logTag, "applyChanges ignored: already in progress")
            return
        }
        // Never apply while a reset/forget/rename/redo is mid-flight
        // (N2): those refuse to start during an apply, and this closes
        // the reverse race (apply starting during one of them).
        if (redoInProgress.get() || resetHistoryInProgress.get() ||
            forgetFolderInProgress.get() || renameFolderInProgress.get()
        ) {
            Log.w(logTag, "applyChanges ignored: another operation in progress")
            applyInProgress.set(false)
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

            val validatedChanges = fileOperationsHelper
                .filterExistingFiles(initialChanges)
                .filter { isClassifiedMedia(it.item) }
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
                savePendingToSavedState(validatedChanges)
            }

            if (validatedChanges.isEmpty()) {
                Log.d(logTag, "applyChanges: All pending changes were for non-existent files. Aborting.")
                _uiState.update { it.copy(isApplyingChanges = false, showSummarySheet = false) }
                unresolvedApplyMarker = false
                // Missing/non-media pending must not resurrect.
                persistMonthPending(
                    emptyList(), flush = true,
                    scrubItemIds = initialChanges.map { it.item.id }.toSet()
                )
                return@launch
            }

            val finalChanges = synchronizeUnindexedChanges(validatedChanges)
            if (finalChanges == null) {
                _uiState.update { it.copy(isApplyingChanges = false, error = "Failed to sync with MediaStore.", showSummarySheet = true) }
                persistMonthCursor(
                    flush = true,
                    stageOverride = MonthResumeStage.REVIEW
                )
                return@launch
            }
            // Durable apply marker before any file operation: death
            // mid-apply restores final review (trash default again),
            // never auto-applies, and warns it may be partial.
            if (_uiState.value.isMonthSession) {
                unresolvedApplyMarker = true
                val markerJob = persistMonthPending(
                    validatedChanges,
                    flush = true,
                    stageOverride = MonthResumeStage.REVIEW,
                    pendingChanged = missingCount > 0,
                    applyInProgress = true
                )
                val markerLanded = markerJob != null &&
                    withTimeoutOrNull(MONTH_PERSIST_FLUSH_TIMEOUT_MS) {
                        markerJob.join()
                        true
                    } == true &&
                    !MonthPendingPersist.isPersistFailed(monthKeyOrNull())
                if (!markerLanded) {
                    // No durable marker: abort before any file
                    // operation rather than risk an unmarked partial
                    // apply. Pending stay in review for retry.
                    unresolvedApplyMarker = false
                    _uiState.update {
                        it.copy(
                            isApplyingChanges = false,
                            showSummarySheet = true,
                            error = context.getString(
                                R.string.failed_apply_changes
                            )
                        )
                    }
                    persistMonthCursor(
                        flush = true,
                        stageOverride = MonthResumeStage.REVIEW,
                        applyInProgress = false
                    )
                    return@launch
                }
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
                // Bounded parallelism (C1): each conversion holds a
                // full-resolution frame (~33MB for 4K) plus retriever
                // buffers; unbounded async on Dispatchers.IO meant
                // 10-20 screenshot decisions could peak at hundreds
                // of MB and OOM mid-apply. Two at a time keeps the
                // peak bounded while still overlapping encode/IO.
                val conversionSemaphore = Semaphore(2)
                val conversionJobs = conversionActions.map { change ->
                    async {
                      conversionSemaphore.withPermit {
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
            unresolvedApplyMarker = _uiState.value.pendingChanges.isNotEmpty()
            persistMonthCursor(
                flush = true,
                stageOverride = MonthResumeStage.REVIEW
            )
          } finally {
            // Never leave the spinner/guard stuck, whatever happened above.
            _uiState.update { it.copy(isApplyingChanges = false) }
            applyInProgress.set(false)
          }
        }
    }


    private fun isClassifiedMedia(item: MediaItem): Boolean =
        MediaClassification.classify(
            path = item.id,
            displayName = item.displayName,
            mimeType = item.mimeType,
            mediaStoreIsVideo = item.isVideo,
            width = item.width,
            height = item.height
        ) != null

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

        // Create a new list, updating with refreshed items where
        // available. Keep the original only if it still classifies
        // as media: a refreshed lookup that now rejects the item
        // (e.g. constants.ts) must drop the decision, not fall
        // back to deleting the unclassified original.
        return changes.mapNotNull { originalChange ->
            refreshedItemsMap[originalChange.item.id]?.let { refreshedItem ->
                originalChange.copy(item = refreshedItem)
            } ?: originalChange.takeIf { isClassifiedMedia(it.item) }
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
                val originalsRemoved = originalChanges
                    .filter {
                        it.action is SwiperAction.Delete ||
                            it.action is SwiperAction.ScreenshotAndDelete
                    }
                    .map { it.item.id }.toSet()
                originalChanges.forEach { change ->
                    when (change.action) {
                        is SwiperAction.Keep, is SwiperAction.Screenshot -> {
                            // Screenshot+Delete trashed the original:
                            // do not mark its path processed (a future
                            // file reusing the path must not be hidden).
                            if (change.item.id !in originalsRemoved) {
                                permanentPathsToStore.add(change.item.id)
                            }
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
                // Converted-image moves are keyed by the new image id,
                // not the original video id: every move destination
                // that still exists is processed at its final path.
                permanentPathsToStore.addAll(moveResults.values.map { it.id })
                if (_rememberProcessedMediaEnabled && permanentPathsToStore.isNotEmpty()) {
                    withContext(NonCancellable) { preferencesRepository.addProcessedMediaPaths(permanentPathsToStore) }
                }

                // Applied month decisions are no longer pending: clear
                // the saved set so re-entering never restores them.
                // Scoped (R1): a filtered session's apply must not erase
                // the other media type's still-pending decisions.
                // Originals that left their path (delete/move/screenshot-
                // delete) are remembered so redo cannot resurrect them.
                // Applied-away originals (delete/move/screenshot-
                // delete) must never be landed on again by sequential
                // navigation, in folder sessions too.
                sessionRemovedItemIds = sessionRemovedItemIds + originalChanges
                    .filter {
                        it.action is SwiperAction.Delete ||
                            it.action is SwiperAction.Move ||
                            it.action is SwiperAction.ScreenshotAndDelete
                    }
                    .map { it.item.id }.toSet()
                var monthResumeCurrent: MediaItem? = null
                var monthResumeIndex = _uiState.value.currentIndex
                if (_uiState.value.isMonthSession) {
                    unresolvedApplyMarker = false
                    val stateBeforeComplete = _uiState.value
                    // One indexed pass: first remaining, first at/after
                    // cursor, and whether the cursor item remains.
                    var firstRemaining: MediaItem? = null
                    var firstRemainingIndex = -1
                    var nextRemaining: MediaItem? = null
                    var nextRemainingIndex = -1
                    var cursorRemaining: MediaItem? = null
                    var cursorRemainingIndex = -1
                    monthSourceItems.forEachIndexed { index, item ->
                        val decided = item.id in sessionProcessedMediaIds ||
                            (_rememberProcessedMediaEnabled &&
                                (item.id in processedMediaIds ||
                                    item.id in permanentPathsToStore))
                        if (!decided &&
                            item.id !in stateBeforeComplete.sessionSkippedMediaIds
                        ) {
                            if (firstRemaining == null) {
                                firstRemaining = item
                                firstRemainingIndex = index
                            }
                            if (nextRemaining == null &&
                                index >= stateBeforeComplete.currentIndex
                            ) {
                                nextRemaining = item
                                nextRemainingIndex = index
                            }
                            if (item.id == stateBeforeComplete.currentItem?.id) {
                                cursorRemaining = item
                                cursorRemainingIndex = index
                            }
                        }
                    }
                    val resumeCurrent = cursorRemaining ?: nextRemaining
                        ?: firstRemaining
                    val resumeIndex = when {
                        cursorRemaining != null -> cursorRemainingIndex
                        nextRemaining != null -> nextRemainingIndex
                        firstRemaining != null -> firstRemainingIndex
                        else -> stateBeforeComplete.currentIndex
                    }
                    monthResumeCurrent = resumeCurrent
                    monthResumeIndex = resumeIndex
                    val hasRemainingWork = resumeCurrent != null ||
                        stateBeforeComplete.sessionSkippedMediaIds.isNotEmpty() ||
                        preservedSkippedIds.isNotEmpty()
                    val resumeAfterApply = currentMonthResumeState(
                        active = hasRemainingWork,
                        stageOverride = if (resumeCurrent != null) {
                            MonthResumeStage.SWIPER
                        } else {
                            MonthResumeStage.COMPLETE
                        },
                        applyInProgress = false
                    )?.copy(
                        currentItemId = resumeCurrent?.id
                            ?: stateBeforeComplete.currentItem?.id,
                        nextItemId = monthSourceItems
                            .getOrNull(resumeIndex + 1)?.id,
                        previousItemId = monthSourceItems
                            .getOrNull(resumeIndex - 1)?.id,
                        currentIndex = resumeIndex.coerceAtLeast(0),
                        excludedIds = preservedExcludedIds,
                        applyInProgress = false
                    )
                    monthKeyOrNull()?.let { monthKey ->
                        clearMonthPendingScoped(
                            monthKey,
                            resumeState = if (hasRemainingWork) {
                                resumeAfterApply
                            } else {
                                null
                            },
                            clearResumeFilter = if (hasRemainingWork) {
                                null
                            } else {
                                stateBeforeComplete.sessionFilter
                            },
                            scrubItemIds = originalChanges
                                .map { it.item.id }.toSet()
                        )
                    }
                    if (!hasRemainingWork) {
                        // Finished: lifecycle must not recreate an
                        // active cursor for a completed month.
                        intentionalExitStarted = true
                    }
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

                // Folder apply: if the current item was just applied
                // away, move sequentially to the next existing item
                // instead of leaving a stale card on screen.
                val stateAfterApply = _uiState.value
                var folderApplyWaiting = false
                val folderResumeIndex = if (
                    !stateAfterApply.isMonthSession &&
                    stateAfterApply.currentItem?.id in sessionRemovedItemIds
                ) {
                    SwiperNavigation.nextSequentialIndex(
                        itemCount = stateAfterApply.allMediaItems.size,
                        currentIndex = stateAfterApply.currentIndex,
                        isTraversable = { index ->
                            val id = stateAfterApply.allMediaItems[index].id
                            id !in sessionRemovedItemIds &&
                                id !in sessionDeletedItemIds
                        }
                    ) { index ->
                        val id = stateAfterApply.allMediaItems[index].id
                        id !in stateAfterApply.sessionSkippedMediaIds &&
                            id !in sessionProcessedMediaIds &&
                            !(_rememberProcessedMediaEnabled &&
                                id in processedMediaIds)
                    }
                } else {
                    -2 // keep current folder position
                }
                if (!stateAfterApply.isMonthSession &&
                    !folderLoadComplete &&
                    folderResumeIndex != -2 &&
                    (folderResumeIndex < 0 ||
                        folderResumeIndex <= stateAfterApply.currentIndex)
                ) {
                    // Applied-away current at the published prefix
                    // end while batches still load: wait for the
                    // sequential successor instead of wrapping or
                    // completing prematurely.
                    folderApplyWaiting = true
                    waitingFolderAdvanceFromIndex =
                        stateAfterApply.currentIndex
                }
                val emptyChanges = emptyList<PendingChange>()
                refreshMonthDecidedIds(emptyChanges)
                val summary = processSummaryLists(emptyChanges, _uiState.value.folderIdToNameMap)
                _uiState.update { it.copy(
                    pendingChanges = emptyChanges,
                    monthDecidedCount = if (it.isMonthSession) {
                        monthDecidedIds.size
                    } else {
                        it.monthDecidedCount
                    },
                    showSummarySheet = false,
                    isApplyingChanges = false,
                    sessionReviewExcludedIds = emptySet(),
                    currentItem = when {
                        it.isMonthSession -> monthResumeCurrent
                        folderApplyWaiting -> null
                        folderResumeIndex >= 0 ->
                            it.allMediaItems.getOrNull(folderResumeIndex)
                        folderResumeIndex == -1 -> null
                        else -> it.currentItem
                    },
                    currentIndex = when {
                        it.isMonthSession && monthResumeCurrent != null ->
                            monthResumeIndex.coerceAtLeast(0)
                        folderResumeIndex >= 0 -> folderResumeIndex
                        else -> it.currentIndex
                    },
                    isLoading = folderApplyWaiting ||
                        waitingFolderAdvanceFromIndex != null,
                    isSortingComplete = when {
                        it.isMonthSession -> monthResumeCurrent == null
                        folderApplyWaiting -> false
                        folderResumeIndex == -1 -> true
                        folderResumeIndex >= 0 -> false
                        else -> it.isSortingComplete
                    },
                    allMediaItems = if (it.isMonthSession) {
                        if (monthResumeCurrent == null) {
                            exposeWholeMonth()
                        } else {
                            expandMonthWindow(
                                monthResumeIndex.coerceAtLeast(0)
                            )
                        }
                    } else {
                        it.allMediaItems
                    },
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
            // Partial apply: pending stay for review/retry and the
            // unresolved marker stays until they are applied or
            // discarded; permanent choice resets on next sheet open.
            unresolvedApplyMarker = _uiState.value.pendingChanges.isNotEmpty()
            persistMonthCursor(
                flush = true,
                stageOverride = MonthResumeStage.REVIEW
            )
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
        // Guarded like decide/redo (N2/R14): starting during an apply
        // would re-init the session (clearing isApplyingChanges)
        // while the apply is still running.
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        if (!forgetFolderInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
          try {
            // Scoped forget: processed marks of this folder only.
            // Pending decisions are deliberately kept (they are not
            // applied history; discarding them is resetPendingChanges),
            // unlike the global reset which clears all pending (R12).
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
            // Re-initialize media to reflect the changes immediately;
            // hold the guard until that init completes (R14).
            initializeMedia(bucketIds, forceReload = true)?.join()
          } finally {
            forgetFolderInProgress.set(false)
          }
        }
    }


    fun confirmFolderSelection(newFolderName: String, addToFavorites: Boolean, alsoMove: Boolean) {
        val searchState = folderSearchManager.state.value

        if (newFolderName.isNotBlank()) {
            val parentPath = searchState.browsePath ?: searchState.searchQuery
            if (parentPath.isNotBlank()) {
                createAndAddTargetFolder(newFolderName, parentPath, addToFavorites, alsoMove, _uiState.value.currentItem)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_parent_location_toast)) }
            }
        }
        else {
            val importPath = searchState.browsePath
            if (importPath != null) {
                importTargetFolder(importPath, addToFavorites, alsoMove, _uiState.value.currentItem)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_folder_import_toast)) }
            }
        }
    }

    fun resetFolderSelectionToDefault() {
        val defaultPath = _uiState.value.defaultCreationPath
        folderSearchManager.selectPath(defaultPath)
    }

    private fun createAndAddTargetFolder(newFolderName: String, parentPath: String, addToFavorites: Boolean, alsoMove: Boolean, itemToMove: MediaItem?) {
        viewModelScope.launch {
            mediaRepository.createNewFolder(newFolderName, parentPath).onSuccess { newFolderPath ->
                lastUsedTargetPath = parentPath
                newlyAddedTargetFolders.update { it + (newFolderPath to newFolderName) }
                sessionHiddenTargetFolders.update { it - newFolderPath }
                folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(newFolderPath, newFolderName))

                if (addToFavorites) {
                    preferencesRepository.addTargetFavoriteFolder(newFolderPath)
                }
                if (alsoMove && itemToMove != null) {
                    // Captured at confirm time; discarded if the user
                    // has since decided another item (R3).
                    moveToFolderFor(itemToMove, newFolderPath)
                }
                dismissAddTargetFolderDialog()
            }.onFailure { exception ->
                val errorMessage = context.getString(R.string.error_prefix, exception.message)
                _uiState.update { it.copy(toastMessage = errorMessage) }
            }
        }
    }

    private fun importTargetFolder(path: String, addToFavorites: Boolean, alsoMove: Boolean, itemToMove: MediaItem?) {
        viewModelScope.launch {
            lastUsedTargetPath = path
            val name = mediaRepository.getFolderNames(setOf(path))[path] ?: path.substringAfterLast('/')
            newlyAddedTargetFolders.update { it + (path to name) }
            sessionHiddenTargetFolders.update { it - path }
            folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(path, name))

            if (addToFavorites) {
                preferencesRepository.addTargetFavoriteFolder(path)
            }
            if (alsoMove && itemToMove != null) {
                moveToFolderFor(itemToMove, path)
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
        // Guarded like decide/redo (N2/R14): renaming a MOVE target
        // mid-apply would rewrite pending the apply is executing.
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        if (!renameFolderInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
          try {
            fileOperationsHelper.renameFolder(oldPath, newName).onSuccess { newPath ->
                preferencesRepository.updateFolderPath(oldPath, newPath)
                if (newlyAddedTargetFolders.value.containsKey(oldPath)) {
                    newlyAddedTargetFolders.update { (it - oldPath) + (newPath to newName) }
                }
                var pendingToPersist: List<PendingChange>? = null
                _uiState.update { currentState ->
                    pendingToPersist = null
                    val currentChanges = currentState.pendingChanges
                    val updatedChanges = currentChanges.map { change ->
                        if (change.action is SwiperAction.Move && change.action.targetFolderPath == oldPath) {
                            change.copy(action = SwiperAction.Move(change.item, newPath))
                        } else {
                            change
                        }
                    }
                    val summary = processSummaryLists(updatedChanges, currentState.folderIdToNameMap)
                    if (updatedChanges != currentChanges) pendingToPersist = updatedChanges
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
                pendingToPersist?.let { persistMonthPending(it) }
            }.onFailure { error ->
                val errorMessage = context.getString(R.string.error_prefix, error.message)
                _uiState.update { it.copy(
                    toastMessage = errorMessage,
                    showRenameDialogForPath = null
                )}
            }
          } finally {
            renameFolderInProgress.set(false)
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
        shareItem(currentItem)
    }

    private fun shareItem(currentItem: MediaItem) {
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
        openItem(currentItem)
    }

    private fun openItem(currentItem: MediaItem) {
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
        if (_uiState.value.isApplyingChanges) return
        logJitSummary()
        if (_uiState.value.pendingChanges.isNotEmpty()) {
            _uiState.update { it.copy(showConfirmExitDialog = true) }
        } else {
            // No pending in memory, but a coalesced persist (e.g. the
            // revert/reset that emptied the list) may not have landed:
            // flush the scoped empty set before leaving so discarded
            // decisions cannot resurrect on re-entry (R6).
            flushMonthPendingAndNavigate()
        }
    }

    /**
     * Leaves the swiper. In a month session pending decisions stay saved
     * for the month and are restored on re-entry (review-only apply);
     * discarding them is the explicit resetPendingChanges() action.
     * Folder sessions keep the previous behaviour.
     */
    fun confirmExit() {
        if (_uiState.value.isApplyingChanges) return
        flushMonthPendingAndNavigate()
    }

    /**
     * "Back to months" from the completion screen (R13): goes through
     * the same pending flush as back/top-bar instead of navigating
     * immediately, so a just-cleared pending set cannot resurrect if
     * the process dies right after the tap. The home search reset is
     * preserved via [NavigationEvent.NavigateUpAndReset].
     */
    fun onBackToMonths() {
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        flushMonthPendingAndNavigate(resetSearch = true)
    }

    /**
     * Flushes pending decisions (no coalescing delay) and navigates up
     * once the write landed, waiting at most
     * [MONTH_PERSIST_FLUSH_TIMEOUT_MS] so the UI never blocks long; the
     * NonCancellable write on the application scope still completes
     * after a timeout, and re-entry reads it once landed (R6).
     */
    private fun flushMonthPendingAndNavigate(resetSearch: Boolean = false) {
        if (!exitFlushInProgress.compareAndSet(false, true)) return
        // Latch before persisting/navigating: destination pause/stop
        // during navigation must not reactivate auto-resume.
        intentionalExitStarted = true
        val flushJob = if (_uiState.value.isMonthSession) {
            // Intentional exit: cursor stays for manual re-entry,
            // active clears so relaunch does not auto-resume.
            persistMonthCursor(flush = true, active = false)
        } else {
            null
        }
        viewModelScope.launch {
            if (flushJob != null) {
                withTimeoutOrNull(MONTH_PERSIST_FLUSH_TIMEOUT_MS) { flushJob.join() }
            }
            logJitSummary()
            sessionHiddenTargetFolders.value = emptySet()
            _uiState.update { it.copy(showConfirmExitDialog = false) }
            _navigationEvent.tryEmit(
                if (resetSearch) NavigationEvent.NavigateUpAndReset
                else NavigationEvent.NavigateUp
            )
            // Released after navigating so re-entering this session
            // can flush again; the double tap in between is ignored.
            exitFlushInProgress.set(false)
        }
    }

    fun cancelExit() {
        _uiState.update { it.copy(showConfirmExitDialog = false) }
    }

    fun cancelExitAndShowSummary() {
        _uiState.update { currentState ->
            val summary = processSummaryLists(currentState.pendingChanges, currentState.folderIdToNameMap)
            currentState.copy(
                showConfirmExitDialog = false,
                showSummarySheet = true,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )
        }
        persistMonthCursor(flush = true)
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

    fun showSummarySheet() {
        // Summary lists are rebuilt here, on open (R3/R11): the swipe
        // path no longer maintains them per decision.
        _uiState.update { currentState ->
            val summary = processSummaryLists(currentState.pendingChanges, currentState.folderIdToNameMap)
            currentState.copy(
                showSummarySheet = true,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )
        }
        persistMonthCursor(flush = true)
    }
    fun dismissSummarySheet() {
        // Not dismissible mid-apply (R14), whatever the caller.
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        _uiState.update { it.copy(showSummarySheet = false) }
        persistMonthCursor(flush = true)
    }

    fun revertLastChange() {
        val lastChange = _uiState.value.pendingChanges.maxByOrNull { it.timestamp }
        if (lastChange != null) {
            revertChange(lastChange)
        }
    }

    fun revertChange(changeToRevert: PendingChange) {
        if (_uiState.value.isApplyingChanges) return
        var pendingToPersist: List<PendingChange>? = null
        _uiState.update { currentState ->
            pendingToPersist = null
            // Timestamp alone can collide for restored decisions decided
            // in the same millisecond: match item + action too.
            val updatedPendingChanges = currentState.pendingChanges.filterNot {
                it.timestamp == changeToRevert.timestamp &&
                    it.item.id == changeToRevert.item.id &&
                    it.action.isExactDecision(changeToRevert.action)
            }
            if (updatedPendingChanges.size != currentState.pendingChanges.size) {
                pendingToPersist = updatedPendingChanges
                if (updatedPendingChanges.none { it.item.id == changeToRevert.item.id }) {
                    unmarkMonthDecidedIfNotProcessed(changeToRevert.item.id)
                }
            }
            savePendingToSavedState(updatedPendingChanges)
            val summary = processSummaryLists(updatedPendingChanges, currentState.folderIdToNameMap)

            val originalItemToRestoreId = changeToRevert.item.id
            // Month: the reverted item may sit beyond the exposed window
            // (restored pending); search the full source and expand.
            val searchList = if (monthSourceItems.isNotEmpty()) {
                monthSourceItems
            } else {
                currentState.allMediaItems
            }
            val restoredItemIndex = searchList.indexOfFirst { it.id == originalItemToRestoreId }
            val currentSwiperIndex = currentState.currentIndex
            val shouldKeepSheetOpen = currentState.showSummarySheet && updatedPendingChanges.isNotEmpty()

            var finalState = currentState.copy(
                pendingChanges = updatedPendingChanges,
                sessionReviewExcludedIds = if (
                    currentState.showSummarySheet &&
                    pendingToPersist != null &&
                    updatedPendingChanges.none {
                        it.item.id == changeToRevert.item.id
                    }
                ) {
                    currentState.sessionReviewExcludedIds + changeToRevert.item.id
                } else {
                    currentState.sessionReviewExcludedIds
                },
                isReviewingSkipped = false,
                skippedReviewVisitedIds = emptySet(),
                monthDecidedCount = if (currentState.isMonthSession) {
                    monthDecidedIds.size
                } else {
                    currentState.monthDecidedCount
                },
                showSummarySheet = shouldKeepSheetOpen,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )

            // Case 1: The reverted item is the one currently being displayed (or was, if sorting is complete).
            if (currentState.isSortingComplete || currentState.currentItem?.id == originalItemToRestoreId) {
                finalState = finalState.copy(
                    isCurrentItemPendingConversion = hasPendingConversion(
                        updatedPendingChanges,
                        currentState.currentItem?.id ?: originalItemToRestoreId
                    )
                )
            }

            // Case 2: The reverted item is a previous item in the swiper list.
            if (restoredItemIndex != -1 && (restoredItemIndex < currentSwiperIndex || currentState.isSortingComplete)) {
                finalState = finalState.copy(
                    allMediaItems = if (monthSourceItems.isNotEmpty()) {
                        expandMonthWindow(restoredItemIndex)
                    } else {
                        currentState.allMediaItems
                    },
                    currentItem = searchList[restoredItemIndex],
                    currentIndex = restoredItemIndex,
                    isSortingComplete = false,
                    error = null,
                    videoPlaybackPosition = 0L,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = hasPendingConversion(
                        updatedPendingChanges, originalItemToRestoreId
                    )
                )
            }
            finalState
        }
        if (_uiState.value.pendingChanges.isEmpty()) {
            unresolvedApplyMarker = false
        }
        // Review exclusions flush immediately: death right after
        // unchecking a Delete must never resurrect it in review.
        pendingToPersist?.let {
            persistMonthPending(
                it,
                flush = _uiState.value.showSummarySheet ||
                    _uiState.value.sessionReviewExcludedIds.isNotEmpty(),
                scrubItemIds = setOf(changeToRevert.item.id)
            )
        }
    }


    /**
     * Explicit discard of all pending decisions. In a month session this
     * also clears the saved pending set for this session's scope only
     * (R1: the other media type's saved decisions survive), bumps the
     * persist generation so a late coalesced write cannot resurrect
     * the discarded decisions (R6), and flushes immediately.
     */
    fun resetPendingChanges() {
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        val discardedIds = _uiState.value.pendingChanges
            .map { it.item.id }.toSet()
        // Invalidate this month's in-flight persist (S2) so it cannot
        // resurrect the discarded decisions; the flush below then
        // writes the empty set under the new generation.
        monthKeyOrNull()?.let { MonthPendingPersist.invalidate(it) }
        refreshMonthDecidedIds(emptyList())
        _uiState.update { currentState ->
            val emptyChanges = emptyList<PendingChange>()
            val summary = processSummaryLists(emptyChanges, currentState.folderIdToNameMap)
            savedStateHandle["pendingChanges"] = null

            val allProcessedIds = sessionProcessedMediaIds +
                    (if (_rememberProcessedMediaEnabled) processedMediaIds else emptySet())
            val searchList = if (monthSourceItems.isNotEmpty()) {
                monthSourceItems
            } else {
                currentState.allMediaItems
            }
            val firstUnprocessedIndex = searchList.indexOfFirst { it.id !in allProcessedIds }

            val (newCurrentItem, newCurrentIndex, newIsSortingComplete) = if (firstUnprocessedIndex != -1) {
                Triple(searchList[firstUnprocessedIndex], firstUnprocessedIndex, false)
            } else {
                Triple(null, currentState.currentIndex, true)
            }

            currentState.copy(
                allMediaItems = if (monthSourceItems.isNotEmpty()) {
                    if (firstUnprocessedIndex >= 0) {
                        expandMonthWindow(firstUnprocessedIndex)
                    } else {
                        exposeWholeMonth()
                    }
                } else {
                    currentState.allMediaItems
                },
                pendingChanges = emptyChanges,
                monthDecidedCount = if (currentState.isMonthSession) {
                    monthDecidedIds.size
                } else {
                    currentState.monthDecidedCount
                },
                sessionSkippedMediaIds = emptySet(),
                sessionReviewExcludedIds = emptySet(),
                isReviewingSkipped = false,
                skippedReviewVisitedIds = emptySet(),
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
        preservedSkippedIds = emptySet()
        preservedExcludedIds = emptySet()
        unresolvedApplyMarker = false
        intentionalExitStarted = false
        // Explicit discard: saved month pending are cleared too
        // (scoped merge with an empty replacement, flushed now), and
        // the cursor snapshot above carries cleared skip/exclusions.
        persistMonthPending(
            emptyList(), flush = true, scrubItemIds = discardedIds
        )
    }

    fun reviewSkippedItems() {
        _uiState.update { currentState ->
            if (currentState.sessionSkippedMediaIds.isEmpty()) return@update currentState

            val searchList = if (monthSourceItems.isNotEmpty()) {
                monthSourceItems
            } else {
                currentState.allMediaItems
            }
            val firstSkippedIndex = searchList.indexOfFirst { it.id in currentState.sessionSkippedMediaIds }

            if (firstSkippedIndex != -1) {
                currentState.copy(
                    allMediaItems = if (monthSourceItems.isNotEmpty()) {
                        expandMonthWindow(firstSkippedIndex)
                    } else {
                        currentState.allMediaItems
                    },
                    currentItem = searchList[firstSkippedIndex],
                    currentIndex = firstSkippedIndex,
                    isSortingComplete = false,
                    showSummarySheet = false,
                    // Preserve the skipped set during the pass: only
                    // an explicit decision removes its own item, and
                    // leaving by thumbnail cannot un-skip the rest.
                    isReviewingSkipped = true,
                    skippedReviewVisitedIds = setOf(searchList[firstSkippedIndex].id),
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = hasPendingConversion(
                        currentState.pendingChanges,
                        searchList[firstSkippedIndex].id
                    )
                )
            } else {
                currentState // Should not happen if button is visible, but safe fallback
            }
        }
        intentionalExitStarted = false
        persistMonthCursor(flush = true)
    }

    /**
     * Global history reset (R12): forgets every processed mark and,
     * via [PreferencesRepository.clearProcessedMediaPaths], every
     * saved month pending decision of all months — a reset must not
     * leave pending decisions to resurrect on re-entry. In-memory
     * pending are dropped too, every month's persist generation is
     * invalidated and the clear runs under the shared write lock, so
     * no late write can undo the reset.
     */
    fun resetProcessedMedia() {
        // Guarded (N2/R14): no reset during an apply, no double-tap
        // launching two clears + two re-inits in race. The guard is
        // held until the re-init completes.
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        if (!resetHistoryInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
          try {
            // Global reset invalidates EVERY month's in-flight persist
            // (S2), then clears under the shared write lock (R1): a
            // late flush either landed before the clear or is
            // discarded, never resurrects cleared pending.
            MonthPendingPersist.invalidateAll()
            MonthPendingPersist.withWriteLock {
                preferencesRepository.clearProcessedMediaPaths()
                preferencesRepository.clearPermanentlySortedFolders()
            }
            MonthPendingPersist.markPersistSucceeded()
            sessionProcessedMediaIds.clear()
            processedMediaIds = emptySet()
            monthDecidedIds.clear()
            savedStateHandle["pendingChanges"] = null
            preservedSkippedIds = emptySet()
            preservedExcludedIds = emptySet()
            _uiState.update { it.copy(
                toastMessage = context.getString(R.string.sorted_media_reset_toast),
                sessionSkippedMediaIds = emptySet(),
                sessionReviewExcludedIds = emptySet(),
                isReviewingSkipped = false,
                skippedReviewVisitedIds = emptySet(),
                pendingChanges = emptyList(),
                monthDecidedCount = 0,
                showSummarySheet = false,
                toDelete = emptyList(),
                toKeep = emptyList(),
                toConvert = emptyList(),
                groupedMoves = emptyList()
            ) }
            initializeMedia(bucketIds, forceReload = true)?.join()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            MonthPendingPersist.markPersistFailed()
            Log.e(logTag, "Reset history failed (${e.javaClass.simpleName})")
            _uiState.update {
                it.copy(toastMessage = context.getString(R.string.history_reset_failed))
            }
          } finally {
            resetHistoryInProgress.set(false)
          }
        }
    }

    // ---- Redo this month ----

    fun requestRedoMonth() {
        if (!_uiState.value.isMonthSession || _uiState.value.isApplyingChanges ||
            redoInProgress.get()
        ) return
        _uiState.update { it.copy(showRedoMonthConfirm = true) }
    }

    fun dismissRedoMonthConfirm() {
        _uiState.update { it.copy(showRedoMonthConfirm = false) }
    }

    /**
     * Forgets processed marks of exactly the still-existing items of the
     * current month, clears its saved pending decisions, and restarts the
     * month session from the hand-off store. Items applied away in this
     * session (deleted/moved) are excluded from the new hand-off, so
     * nothing is resurrected; other months and folders are untouched.
     */
    fun confirmRedoMonth() {
        val month = _uiState.value.sessionMonth
        val isUnknownDate = _uiState.value.sessionUnknownDate
        if (month == null && !isUnknownDate) return
        if (_uiState.value.isApplyingChanges || applyInProgress.get()) return
        // Anti double-tap (R12): a second confirm must not reset the
        // session the first redo just restarted.
        if (!redoInProgress.compareAndSet(false, true)) return
        _uiState.update { it.copy(showRedoMonthConfirm = false) }
        val monthKey = MonthPendingCodec.pendingKey(month, isUnknownDate)!!
        viewModelScope.launch {
            try {
                val remainingItems = monthSourceItems
                    .filterNot {
                        it.id in sessionRemovedItemIds ||
                            it.id in sessionDeletedItemIds
                    }
                val processed = preferencesRepository.processedMediaPathsFlow.first()
                val forgetIds = MonthRedo.forgetIds(remainingItems.map { it.id }, processed)
                // Invalidate this month only (S2): another month's
                // flush must survive a redo here.
                MonthPendingPersist.invalidate(monthKey)
                // Scoped clear (R1): redoing a filtered session forgets
                // only its own items; the other type's pending survive.
                MonthPendingPersist.withWriteLock {
                    preferencesRepository.redoMonthSession(
                        monthKey, monthScopeItemIds, forgetIds,
                        _uiState.value.sessionFilter
                    )
                }
                MonthPendingPersist.markPersistSucceeded(monthKey)
                processedMediaIds = processedMediaIds - forgetIds
                // New hand-off token: initializeMedia resets the session
                // and re-reads processed/pending (now forgotten/cleared).
                MonthSessionStore.set(
                    remainingItems, month,
                    filter = _uiState.value.sessionFilter,
                    isUnknownDate = isUnknownDate
                )
                // Hold redoInProgress until the re-init completes
                // (R14): releasing it right after the launch let a
                // second redo re-run forget+clear on the restarting
                // session.
                initializeMedia(bucketIds)?.join()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MonthPendingPersist.markPersistFailed(monthKey)
                Log.e(logTag, "Redo month failed (${e.javaClass.simpleName})")
                _uiState.update { it.copy(error = context.getString(R.string.failed_apply_changes)) }
            } finally {
                redoInProgress.set(false)
            }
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

    /**
     * Coalesced folder-session prewarm (C2): paths from every loading
     * batch accumulate in one queue drained by a single IO job in
     * chunks, instead of one concurrent scan+query job per batch.
     * Paths queued while a chunk runs are picked up by the same job;
     * a new job starts only when the queue had fully drained.
     */
    private fun queueThumbnailPrewarm(paths: List<String>) {
        synchronized(prewarmQueueLock) {
            prewarmQueue.addAll(paths)
            if (prewarmJob?.isActive == true) return
            prewarmJob = viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    val chunk = synchronized(prewarmQueueLock) {
                        if (prewarmQueue.isEmpty()) {
                            prewarmJob = null
                            return@launch
                        }
                        val next = prewarmQueue.take(ThumbnailPrewarmer.MAX_ITEMS_PER_CALL)
                        prewarmQueue.removeAll(next.toSet())
                        next
                    }
                    Log.d(jitlogTag, "Pre-warming ${chunk.size} un-indexed files (coalesced queue).")
                    thumbnailPrewarmer.prewarm(chunk)
                }
            }
        }
    }

    private fun prewarmNextImages() {
        val state = _uiState.value
        if (state.allMediaItems.isEmpty() || state.isSortingComplete) return
        // Sequential navigation shows the next items regardless of
        // decision state (re-traversal), so prewarm exactly those:
        // bounded scan, stop at 3 candidates, skip videos and
        // applied-away originals. Strip thumbnail size (R7), deduped
        // in CoilPreloader.
        val nextItems = mutableListOf<MediaItem>()
        val scanEnd = minOf(
            state.allMediaItems.size,
            state.currentIndex + 1 + PREWARM_SCAN_LIMIT
        )
        for (index in (state.currentIndex + 1) until scanEnd) {
            if (nextItems.size >= 3) break
            val item = state.allMediaItems[index]
            if (item.isVideo || item.id in sessionRemovedItemIds) continue
            nextItems += item
        }
        if (nextItems.isNotEmpty()) {
            coilPreloader.preload(nextItems, stripThumbnailPx)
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
