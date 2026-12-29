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

import com.cleansweep.ui.icons.AppIcons

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.TextureView
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.forEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleansweep.R
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.AppMenuDivider
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.components.RenameFolderDialog
import com.cleansweep.ui.components.rememberReduceMotion
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthSessionStore
import com.cleansweep.ui.screens.session.rememberMonthYearLabel
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ButtonDefaults
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DecimalFormat
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SwiperScreen(
    windowSizeClass: WindowSizeClass,
    bucketIds: List<String>,
    onNavigateUp: () -> Unit,
    onNavigateUpAndReset: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToDuplicates: () -> Unit = {},
    viewModel: SwiperViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val invertSwipe by viewModel.invertSwipe.collectAsStateWithLifecycle()
    val swipeSensitivity by viewModel.swipeSensitivity.collectAsStateWithLifecycle()
    val swipeDownAction by viewModel.swipeDownAction.collectAsStateWithLifecycle()
    val folderBarLayout by viewModel.folderBarLayout.collectAsStateWithLifecycle()
    val folderNameLayout by viewModel.folderNameLayout.collectAsStateWithLifecycle()
    val skipPartialExpansion by viewModel.skipPartialExpansion.collectAsStateWithLifecycle()
    val screenshotDeletesVideo by viewModel.screenshotDeletesVideo.collectAsStateWithLifecycle()
    val addFolderFocusTarget by viewModel.addFolderFocusTarget.collectAsStateWithLifecycle()
    val addFavoriteToTargetByDefault by viewModel.addFavoriteToTargetByDefault.collectAsStateWithLifecycle()
    val hintOnExistingFolderName by viewModel.hintOnExistingFolderName.collectAsStateWithLifecycle()
    val appContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isExpandedScreen = windowSizeClass.widthSizeClass > WindowWidthSizeClass.Compact
    val folderSearchState by viewModel.folderSearchManager.state.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    // --- Decision exit animation (visual only) ---
    // The decision is registered with the ViewModel synchronously, exactly
    // as before; a non-interactive "ghost" copy of the decided card then
    // springs out over the next card, which is already live for input.
    // Rapid swipes/taps therefore decide the item actually shown, never
    // wait for the animation, and cannot double-decide the ghost item:
    // the ghost has no gesture/semantics, and the ViewModel guards
    // (expectedItemId / stale-change / duplicate checks) stay the single
    // source of truth for what gets recorded.
    val reduceMotion = rememberReduceMotion()
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) {
        when (swipeSensitivity) {
            SwipeSensitivity.LOW -> 60.dp.toPx()
            SwipeSensitivity.MEDIUM -> 80.dp.toPx()
            SwipeSensitivity.HIGH -> 140.dp.toPx()
        }
    }
    // State holder (not a delegated var) so finish callbacks captured by
    // a ghost's LaunchedEffect always filter the *current* list: with a
    // composition snapshot, a later ghost finishing could resurrect an
    // earlier one that had already been removed.
    val exitingCardsState = remember { mutableStateOf<List<ExitingCard>>(emptyList()) }
    val exitingCards by exitingCardsState
    // Ghosts do not survive completion (N3): deciding the last item
    // left its ghost queued while the completion screen replaced the
    // card, and it reappeared animating on "review skipped" re-entry.
    LaunchedEffect(uiState.isSortingComplete, uiState.currentItem?.id) {
        if (uiState.isSortingComplete && uiState.currentItem == null) {
            exitingCardsState.value = emptyList()
        }
    }
    var exitToken by remember { mutableLongStateOf(0L) }
    // Plain holder, not snapshot state: the size is only read when a
    // ghost is queued, and writing it from layout must not recompose
    // the whole screen whenever the next card's aspect ratio differs.
    val cardSizeHolder = remember { object { var size: IntSize = IntSize.Zero } }

    fun queueCardExit(
        decision: CardExitDecision,
        direction: Offset,
        from: Offset,
        velocity: Offset
    ) {
        if (reduceMotion) return
        // Read the freshest state, not the composition snapshot: after a
        // synchronous decision the flow already points at the next item,
        // so a second rapid tap ghosts the item it is about to decide.
        val state = viewModel.uiState.value
        if (state.isApplyingChanges) return
        val item = state.currentItem ?: return
        exitToken += 1
        // Cap the stack: with very rapid decisions older ghosts are
        // already off-screen; dropping them bounds composition cost.
        exitingCardsState.value = (exitingCardsState.value + ExitingCard(
            token = exitToken,
            item = item,
            decision = decision,
            direction = direction,
            from = from,
            velocity = velocity,
            // Captured now, from the layout holder of the card being
            // decided: reading it later in composition would give the
            // next card's size when aspect ratios differ.
            cardSizePx = cardSizeHolder.size,
            swipeThresholdPx = swipeThresholdPx
        )).takeLast(3)
    }

    // Keep exits on the side a keep-swipe would take (invert-swipe aware,
    // via the same mapping the gesture uses); delete exits opposite.
    val keepDirection = if (
        SwipeMapping.swipeAction(SwipeDirection.RIGHT, invertSwipe) == SwiperDecision.KEEP
    ) Offset(1f, 0f) else Offset(-1f, 0f)
    val deleteDirection = Offset(-keepDirection.x, 0f)

    fun onSwipeLeftDecision(from: Offset, velocity: Offset) {
        val decision = when (SwipeMapping.swipeAction(SwipeDirection.LEFT, invertSwipe)) {
            SwiperDecision.KEEP -> CardExitDecision.KEEP
            SwiperDecision.DELETE -> CardExitDecision.DELETE
        }
        queueCardExit(decision, Offset(-1f, 0f), from, velocity)
        viewModel.handleSwipeLeft()
    }

    fun onSwipeRightDecision(from: Offset, velocity: Offset) {
        val decision = when (SwipeMapping.swipeAction(SwipeDirection.RIGHT, invertSwipe)) {
            SwiperDecision.KEEP -> CardExitDecision.KEEP
            SwiperDecision.DELETE -> CardExitDecision.DELETE
        }
        queueCardExit(decision, Offset(1f, 0f), from, velocity)
        viewModel.handleSwipeRight()
    }

    fun onSwipeDownDecision(from: Offset, velocity: Offset) {
        if (swipeDownAction == SwipeDownAction.SKIP_ITEM) {
            queueCardExit(CardExitDecision.SKIP, Offset(0f, 1f), from, velocity)
            // handleSkip() directly, not handleSwipeDown(): the latter
            // resolves the action asynchronously in viewModelScope, so the
            // skip could land on the *next* item if the user acts again
            // before it runs. The UI already knows the configured action,
            // and handleSkip captures expectedItemId synchronously.
            // Semantics are identical; only the timing is made safe.
            viewModel.handleSkip()
        } else {
            // Share / open / add-folder / move-to-edit are not instant
            // decisions (move-to-edit completes asynchronously): the card
            // springs back in MediaItemCard and the action runs as before,
            // so no ghost can outrun or mislabel the actual outcome.
            viewModel.handleSwipeDown()
        }
    }

    fun onDeleteButton() {
        queueCardExit(CardExitDecision.DELETE, deleteDirection, Offset.Zero, Offset.Zero)
        viewModel.decideDelete()
    }

    fun onKeepButton() {
        queueCardExit(CardExitDecision.KEEP, keepDirection, Offset.Zero, Offset.Zero)
        viewModel.decideKeep()
    }

    fun onSkipButton() {
        queueCardExit(CardExitDecision.SKIP, Offset(0f, 1f), Offset.Zero, Offset.Zero)
        viewModel.handleSkip()
    }

    BackHandler {
        // Always through the ViewModel: it flushes saved month pending
        // before navigating, even when sorting is complete (F1).
        viewModel.onNavigateUp()
    }

    LaunchedEffect(Unit) {
        viewModel.navigationEvent.collectLatest { event ->
            when (event) {
                is NavigationEvent.NavigateUp -> onNavigateUp()
                is NavigationEvent.NavigateUpAndReset -> onNavigateUpAndReset()
            }
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(appContext).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
        }
    }
    LaunchedEffect(uiState.videoPlaybackSpeed) {
        exoPlayer.setPlaybackSpeed(uiState.videoPlaybackSpeed)
    }
    LaunchedEffect(uiState.isVideoMuted) {
        exoPlayer.volume = if (uiState.isVideoMuted) 0f else 1f
    }
    uiState.showRenameDialogForPath?.let { path ->
        val folderName = uiState.targetFolders.find { it.first == path }?.second
        if (folderName != null) {
            RenameFolderDialog(
                currentFolderName = folderName,
                onConfirm = { newName ->
                    viewModel.renameTargetFolder(path, newName)
                },
                onDismiss = { viewModel.dismissRenameDialog() }
            )
        }
    }
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Exact resume: flush cursor + dirty pending when
                    // the app leaves the foreground (close/reboot).
                    viewModel.flushMonthSessionForLifecycle()
                    if (exoPlayer.isPlaying) {
                        viewModel.saveVideoPlaybackPosition(exoPlayer.currentPosition)
                        exoPlayer.pause()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    viewModel.flushMonthSessionForLifecycle()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (uiState.currentItem?.isVideo == true) {
                        exoPlayer.play()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }
    LaunchedEffect(uiState.currentItem) {
        val currentItem = uiState.currentItem
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        if (currentItem != null && currentItem.isVideo) {
            val exoMediaItem = ExoMediaItem.fromUri(currentItem.uri)
            exoPlayer.setMediaItem(exoMediaItem)
            exoPlayer.prepare()

            if (uiState.videoPlaybackPosition > 0L) {
                exoPlayer.seekTo(uiState.videoPlaybackPosition)
            }
            exoPlayer.playWhenReady = true
        }
    }
    LaunchedEffect(bucketIds) {
        viewModel.initializeMedia(bucketIds)
    }
    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }
    // Pending-persist failure (S3): toast on the transition to failed
    // and once when entering while it is still failed; the flag stays
    // true until a write succeeds, so there is no per-swipe spam.
    val monthPersistFailedMessage = stringResource(R.string.month_pending_persist_failed)
    LaunchedEffect(uiState.monthPersistFailed) {
        if (uiState.monthPersistFailed) {
            Toast.makeText(appContext, monthPersistFailedMessage, Toast.LENGTH_LONG).show()
        }
    }
    if (uiState.showConfirmExitDialog) {
        // Month sessions save pending decisions on exit (restored on
        // return, applied only from review); folder sessions discard.
        val isMonth = uiState.isMonthSession
        val isUnknownDate = uiState.sessionUnknownDate
        AlertDialog(
            onDismissRequest = { viewModel.cancelExit() },
            title = {
                Text(stringResource(
                    when {
                        isUnknownDate -> R.string.unknown_date_exit_title
                        isMonth -> R.string.month_exit_title
                        else -> R.string.unsaved_changes_title
                    }))
            },
            text = {
                Text(stringResource(
                    when {
                        isUnknownDate -> R.string.unknown_date_exit_message
                        isMonth -> R.string.month_exit_message
                        else -> R.string.unsaved_changes_message
                    }))
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmExit() }
                ) {
                    Text(stringResource(
                        if (isMonth) R.string.month_exit_save_action
                        else R.string.cancel_all_changes))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelExitAndShowSummary() }) {
                    Text(stringResource(R.string.review_changes))
                }
            }
        )
    }
    if (uiState.showRedoMonthConfirm) {
        val isUnknownDate = uiState.sessionUnknownDate
        val monthLabel = if (isUnknownDate) {
            stringResource(R.string.month_unknown_date_title)
        } else {
            rememberMonthYearLabel(uiState.sessionMonth)
        }
        // Redo scope follows the session's media-type filter: redoing
        // a filtered session must not read as redoing the whole month.
        val redoFilter = MonthSessionStore.snapshot?.filter ?: MediaTypeFilter.ALL
        AlertDialog(
            onDismissRequest = viewModel::dismissRedoMonthConfirm,
            title = {
                Text(stringResource(
                    if (isUnknownDate) R.string.month_unknown_redo_confirm_title
                    else R.string.month_redo_confirm_title
                ))
            },
            text = {
                Text(
                    if (isUnknownDate) {
                        stringResource(
                            when (redoFilter) {
                                MediaTypeFilter.ALL ->
                                    R.string.month_unknown_redo_confirm_message
                                MediaTypeFilter.IMAGES ->
                                    R.string.month_unknown_redo_confirm_message_images
                                MediaTypeFilter.VIDEOS ->
                                    R.string.month_unknown_redo_confirm_message_videos
                            }
                        )
                    } else {
                        stringResource(
                            when (redoFilter) {
                                MediaTypeFilter.ALL -> R.string.month_redo_confirm_message
                                MediaTypeFilter.IMAGES -> R.string.month_redo_confirm_message_images
                                MediaTypeFilter.VIDEOS -> R.string.month_redo_confirm_message_videos
                            },
                            monthLabel
                        )
                    }
                )
            },
            confirmButton = {
                Button(onClick = viewModel::confirmRedoMonth) {
                    Text(
                        stringResource(
                            when {
                                isUnknownDate && redoFilter == MediaTypeFilter.IMAGES ->
                                    R.string.month_unknown_redo_images
                                isUnknownDate && redoFilter == MediaTypeFilter.VIDEOS ->
                                    R.string.month_unknown_redo_videos
                                isUnknownDate -> R.string.month_unknown_redo
                                redoFilter == MediaTypeFilter.ALL ->
                                    R.string.month_redo_confirm_action
                                redoFilter == MediaTypeFilter.IMAGES ->
                                    R.string.month_redo_images
                                else -> R.string.month_redo_videos
                            }
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRedoMonthConfirm) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("") }, // Not sure
                navigationIcon = {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            positioning = TooltipAnchorPosition.Above,
                            spacingBetweenTooltipAndAnchor = 4.dp
                        ),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.navigate_back)) } },
                        state = rememberTooltipState()
                    ) {
                        IconButton(onClick = { viewModel.onNavigateUp() }) {
                            Icon(AppIcons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.navigate_back))
                        }
                    }
                },
                actions = {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            positioning = TooltipAnchorPosition.Above,
                            spacingBetweenTooltipAndAnchor = 4.dp
                        ),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.find_duplicates)) } },
                        state = rememberTooltipState()
                    ) {
                        // Also disabled during an apply (R2): Duplicates
                        // has its own Settings gear, so leaving through
                        // here would reach the reset anyway.
                        IconButton(onClick = onNavigateToDuplicates, enabled = !uiState.isApplyingChanges) {
                            Icon(AppIcons.Filled.ControlPointDuplicate, contentDescription = stringResource(R.string.find_duplicates))
                        }
                    }
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            positioning = TooltipAnchorPosition.Above,
                            spacingBetweenTooltipAndAnchor = 4.dp
                        ),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.settings)) } },
                        state = rememberTooltipState()
                    ) {
                        // Settings unreachable during an apply (R2): a
                        // history reset from there mid-apply would be
                        // silently undone by the apply completing.
                        IconButton(onClick = onNavigateToSettings, enabled = !uiState.isApplyingChanges) { Icon(AppIcons.Filled.Settings, contentDescription = stringResource(R.string.settings)) }
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .focusRequester(focusRequester)
                .focusable()
                .onKeyEvent { event ->
                    // Hardware volume keys belong to the system: never
                    // consume them, so Android adjusts the media volume
                    // and shows its side volume panel. The only app-side
                    // reaction is unmuting the player on Volume Up, since
                    // videos start muted (player volume 0) and raising the
                    // system volume alone would stay silent.
                    // repeatCount == 0: unmute once per press. Holding
                    // the key repeats ACTION_DOWN to raise the system
                    // volume; repeats must not re-toggle or re-toast
                    // "no audio" on a silent video.
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                        event.nativeKeyEvent.repeatCount == 0 &&
                        event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_VOLUME_UP &&
                        uiState.isVideoMuted &&
                        uiState.currentItem?.isVideo == true
                    ) {
                        val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                        viewModel.toggleMute(hasAudio)
                    }
                    false
                }
        ) {
            when {
                uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                uiState.error != null -> ErrorMessage(message = uiState.error!!, onRetry = { viewModel.initializeMedia(bucketIds) })
                uiState.currentItem != null -> {
                    if (isExpandedScreen) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            SwiperSpongeColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .zIndex(1f),
                                uiState = uiState,
                                viewModel = viewModel,
                                exoPlayer = exoPlayer,
                                invertSwipe = invertSwipe,
                                sensitivity = swipeSensitivity,
                                swipeDownAction = swipeDownAction,
                                screenshotDeletesVideo = screenshotDeletesVideo,
                                folderNameLayout = folderNameLayout,
                                exitingCards = exitingCards,
                                onCardSizeChanged = { cardSizeHolder.size = it },
                                onExitingCardFinished = { token ->
                                    exitingCardsState.value =
                                        exitingCardsState.value.filterNot { it.token == token }
                                },
                                onSwipeLeft = ::onSwipeLeftDecision,
                                onSwipeRight = ::onSwipeRightDecision,
                                onSwipeDown = ::onSwipeDownDecision,
                                onDeleteButton = ::onDeleteButton,
                                onKeepButton = ::onKeepButton,
                                onSkipButton = ::onSkipButton
                            )
                            Box(modifier = Modifier
                                .fillMaxHeight()
                                .width(340.dp)) {
                                BottomFolderBar(
                                    targetFolders = uiState.targetFolders,
                                    compactFoldersView = uiState.compactFoldersView,
                                    isFolderBarExpanded = uiState.isFolderBarExpanded,
                                    onSetExpanded = viewModel::setFolderBarExpanded,
                                    currentTheme = uiState.currentTheme,
                                    useLegacyFolderIcons = uiState.useLegacyFolderIcons,
                                    pendingChangesCount = uiState.pendingChanges.size,
                                    currentItem = uiState.currentItem,
                                    targetFavorites = uiState.targetFavorites,
                                    isSkipButtonHidden = uiState.isSkipButtonHidden,
                                    onSelectFolder = viewModel::moveToFolder,
                                    onLongPressFolder = viewModel::showFolderMenu,
                                    onCreateNewAlbum = viewModel::showAddTargetFolderDialog,
                                    onToggleExpansion = viewModel::toggleFolderBarExpansion,
                                    onShowSummary = viewModel::showSummarySheet,
                                    onUndo = viewModel::revertLastChange,
                                    onSkip = ::onSkipButton,
                                    layout = FolderBarLayout.VERTICAL,
                                    folderName = if (folderNameLayout == FolderNameLayout.BELOW) uiState.currentItem!!.bucketName else null
                                )
                            }
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            SwiperSpongeColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .zIndex(1f),
                                uiState = uiState,
                                viewModel = viewModel,
                                exoPlayer = exoPlayer,
                                invertSwipe = invertSwipe,
                                sensitivity = swipeSensitivity,
                                swipeDownAction = swipeDownAction,
                                screenshotDeletesVideo = screenshotDeletesVideo,
                                folderNameLayout = folderNameLayout,
                                exitingCards = exitingCards,
                                onCardSizeChanged = { cardSizeHolder.size = it },
                                onExitingCardFinished = { token ->
                                    exitingCardsState.value =
                                        exitingCardsState.value.filterNot { it.token == token }
                                },
                                onSwipeLeft = ::onSwipeLeftDecision,
                                onSwipeRight = ::onSwipeRightDecision,
                                onSwipeDown = ::onSwipeDownDecision,
                                onDeleteButton = ::onDeleteButton,
                                onKeepButton = ::onKeepButton,
                                onSkipButton = ::onSkipButton
                            )
                            BottomFolderBar(
                                targetFolders = uiState.targetFolders,
                                compactFoldersView = uiState.compactFoldersView,
                                isFolderBarExpanded = uiState.isFolderBarExpanded,
                                onSetExpanded = viewModel::setFolderBarExpanded,
                                currentTheme = uiState.currentTheme,
                                useLegacyFolderIcons = uiState.useLegacyFolderIcons,
                                pendingChangesCount = uiState.pendingChanges.size,
                                currentItem = uiState.currentItem,
                                targetFavorites = uiState.targetFavorites,
                                isSkipButtonHidden = uiState.isSkipButtonHidden,
                                onSelectFolder = viewModel::moveToFolder,
                                onLongPressFolder = viewModel::showFolderMenu,
                                onCreateNewAlbum = viewModel::showAddTargetFolderDialog,
                                onToggleExpansion = viewModel::toggleFolderBarExpansion,
                                onShowSummary = viewModel::showSummarySheet,
                                onUndo = viewModel::revertLastChange,
                                onSkip = ::onSkipButton,
                                layout = folderBarLayout,
                                folderName = if (folderNameLayout == FolderNameLayout.BELOW) uiState.currentItem!!.bucketName else null
                            )
                        }
                    }
                }
                uiState.isSortingComplete && uiState.pendingChanges.isEmpty() -> {
                    if (uiState.isMonthSession) {
                        // Month session finished: dedicated screen, no
                        // folder/reset wording in this context.
                        MonthCompleteScreen(
                            month = uiState.sessionMonth,
                            isUnknownDate = uiState.sessionUnknownDate,
                            totalCount = uiState.monthTotalCount,
                            decidedCount = uiState.monthDecidedCount,
                            skippedCount = uiState.sessionSkippedMediaIds.size,
                            filter = MonthSessionStore.snapshot?.filter
                                ?: MediaTypeFilter.ALL,
                            onBackToMonths = viewModel::onBackToMonths,
                            onValidateMissing = viewModel::validateCompletionMissing,
                            onRedoMonth = viewModel::requestRedoMonth,
                            onReviewSkipped = viewModel::reviewSkippedItems
                        )
                    } else {
                        val rememberProcessedMedia by viewModel.rememberProcessedMedia.collectAsStateWithLifecycle()
                        AlreadyOrganizedDialog(
                            onSelectNewFolders = onNavigateUpAndReset,
                            showResetHistoryButton = rememberProcessedMedia,
                            onResetHistory = viewModel::resetProcessedMedia,
                            onResetSingleFolderHistory = viewModel::showForgetMediaInFolderDialog,
                            skippedCount = uiState.sessionSkippedMediaIds.size,
                            onReviewSkipped = viewModel::reviewSkippedItems,
                            onClose = { (appContext as? Activity)?.finish() }
                        )
                    }
                }
                else -> {
                    NoMoreItemsMessage(
                        pendingChanges = uiState.pendingChanges,
                        onShowSummarySheet = viewModel::showSummarySheet
                    )
                }
            }
            if (uiState.showAddTargetFolderDialog) {
                AddTargetFolderDialog(
                    folderSearchState = folderSearchState,
                    addFolderFocusTarget = addFolderFocusTarget,
                    addFavoriteToTargetByDefault = addFavoriteToTargetByDefault,
                    hintOnExistingFolderName = hintOnExistingFolderName,
                    currentItemPath = uiState.currentItem?.id,
                    targetFavorites = uiState.targetFavorites,
                    onDismissRequest = viewModel::dismissAddTargetFolderDialog,
                    onSearchQueryChange = viewModel.folderSearchManager::updateSearchQuery,
                    onPathSelected = viewModel::onPathSelected,
                    onSearchFocusChanged = viewModel::onSearchFocusChanged,
                    onResetFolderSelection = viewModel::resetFolderSelectionToDefault,
                    onConfirm = viewModel::confirmFolderSelection
                )
            }
            if (uiState.showForgetMediaSearchDialog) {
                var showConfirmDialog by remember { mutableStateOf(false) }
                val folderToForget = folderSearchState.browsePath
                FolderSearchDialog(
                    state = folderSearchState,
                    title = stringResource(R.string.forget_sorted_media_title),
                    searchLabel = stringResource(R.string.search_folder_reset_label),
                    confirmButtonText = stringResource(R.string.forget_action),
                    autoConfirmOnSelection = false,
                    onDismiss = viewModel::dismissForgetMediaSearchDialog,
                    onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
                    onFolderSelected = viewModel::onPathSelected,
                    onConfirm = {
                        if (folderToForget != null) {
                            showConfirmDialog = true
                        }
                    }
                )
                if (showConfirmDialog && folderToForget != null) {
                    AlertDialog(
                        onDismissRequest = { showConfirmDialog = false },
                        title = { Text(stringResource(R.string.forget_confirm_title)) },
                        text = { Text(stringResource(R.string.forget_confirm_body, File(folderToForget).name)) },
                        confirmButton = {
                            Button(onClick = {
                                viewModel.forgetSortedMediaInFolder(folderToForget)
                                showConfirmDialog = false
                                viewModel.dismissForgetMediaSearchDialog()
                            }) { Text(stringResource(R.string.confirm)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showConfirmDialog = false }) { Text(stringResource(R.string.cancel)) }
                        }
                    )
                }
            }
            FolderContextMenu(
                folderMenuState = uiState.folderMenuState,
                targetFavorites = uiState.targetFavorites,
                onDismiss = viewModel::dismissFolderMenu,
                onRename = viewModel::showRenameDialog,
                onToggleFavorite = viewModel::toggleTargetFavorite,
                onRemove = viewModel::removeTargetFolder
            )
            MediaItemContextMenu(
                isVisible = uiState.showMediaItemMenu,
                menuOffset = uiState.mediaItemMenuOffset,
                currentItem = uiState.currentItem,
                isPendingConversion = uiState.isCurrentItemPendingConversion,
                exoPlayer = exoPlayer,
                onDismiss = viewModel::dismissMediaItemMenu,
                onScreenshot = viewModel::addScreenshotChange,
                onMoveToEdit = viewModel::moveToEditFolder,
                onShare = viewModel::shareCurrentItem,
                onOpen = viewModel::openCurrentItem
            )
        }
        if (uiState.showSummarySheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartialExpansion)
            val summaryListState = rememberLazyListState()
            val isAmoled = uiState.currentTheme == AppTheme.AMOLED
            val containerColor = if (isAmoled) {
                MaterialTheme.colorScheme.surface
            } else {
                BottomSheetDefaults.ContainerColor
            }
            val tonalElevation = if (isAmoled) 0.dp else BottomSheetDefaults.Elevation

            if (uiState.pendingChanges.isEmpty()) {
                LaunchedEffect(Unit) {
                    viewModel.dismissSummarySheet()
                }
            }

            ModalBottomSheet(
                // Not dismissible while applying: leaving mid-apply
                // would cancel it with files already moved (F3).
                onDismissRequest = {
                    if (!uiState.isApplyingChanges) viewModel.dismissSummarySheet()
                },
                sheetState = sheetState,
                containerColor = containerColor,
                tonalElevation = tonalElevation,
                modifier = Modifier.fillMaxWidth(),
                contentWindowInsets = { WindowInsets(0) }
            ) {
                SummarySheet(
                    pendingChanges = uiState.pendingChanges,
                    toDelete = uiState.toDelete,
                    toKeep = uiState.toKeep,
                    toConvert = uiState.toConvert,
                    groupedMoves = uiState.groupedMoves,
                    isApplyingChanges = uiState.isApplyingChanges,
                    folderIdNameMap = uiState.folderIdToNameMap,
                    onDismiss = viewModel::dismissSummarySheet,
                    onConfirm = { viewModel.applyChanges(it) },
                    onResetChanges = viewModel::resetPendingChanges,
                    onRevertChange = viewModel::revertChange,
                    viewMode = uiState.summaryViewMode,
                    onToggleViewMode = viewModel::toggleSummaryViewMode,
                    applyChangesButtonLabel = stringResource(R.string.apply_changes_button),
                    cancelChangesButtonLabel = stringResource(R.string.cancel_all_changes),
                    sheetScrollState = summaryListState,
                    isMaximized = uiState.useFullScreenSummarySheet,
                    onDynamicHeightChange = { shouldBeMaximized ->
                        scope.launch {
                            if (shouldBeMaximized) {
                                if (sheetState.currentValue != SheetValue.Expanded) {
                                    sheetState.expand()
                                }
                            } else {
                                if (sheetState.currentValue == SheetValue.Expanded) {
                                    sheetState.show()
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}

/**
 * Sponge-style chrome around [MainContent], shared by the compact (vertical)
 * and expanded (horizontal) layouts: thumbnail strip and info row above the
 * media, large decision buttons and Proceed below it. The folder bar stays
 * where each layout already puts it (below in compact, side panel in expanded).
 */
@Composable
private fun SwiperSpongeColumn(
    modifier: Modifier = Modifier,
    uiState: SwiperUiState,
    viewModel: SwiperViewModel,
    exoPlayer: ExoPlayer,
    invertSwipe: Boolean,
    sensitivity: SwipeSensitivity,
    swipeDownAction: SwipeDownAction,
    screenshotDeletesVideo: Boolean,
    folderNameLayout: FolderNameLayout,
    exitingCards: List<ExitingCard>,
    onCardSizeChanged: (IntSize) -> Unit,
    onExitingCardFinished: (Long) -> Unit,
    onSwipeLeft: (Offset, Offset) -> Unit,
    onSwipeRight: (Offset, Offset) -> Unit,
    onSwipeDown: (Offset, Offset) -> Unit,
    onDeleteButton: () -> Unit,
    onKeepButton: () -> Unit,
    onSkipButton: () -> Unit
) {
    val currentItem = uiState.currentItem ?: return
    // Stable lambda so thumbnails can skip recomposition when only the
    // current index/status of other items changed.
    val onJumpToIndex = remember(viewModel) { viewModel::jumpToIndex }
    Column(modifier) {
        SpongeThumbnailStrip(
            items = uiState.allMediaItems,
            currentIndex = uiState.currentIndex,
            // Month sessions page a window of the month: the a11y total
            // is the month size, not the loaded window size.
            totalCount = if (uiState.isMonthSession && uiState.monthTotalCount > 0) {
                uiState.monthTotalCount
            } else {
                uiState.allMediaItems.size
            },
            pendingChanges = uiState.pendingChanges,
            skippedMediaIds = uiState.sessionSkippedMediaIds,
            imageLoader = viewModel.imageLoader,
            onJumpToIndex = onJumpToIndex
        )
        SpongeInfoRow(
            currentItem = currentItem,
            currentIndex = uiState.currentIndex,
            totalCount = if (uiState.isMonthSession) uiState.monthTotalCount
                else uiState.allMediaItems.size
        )
        MainContent(
            modifier = Modifier.weight(1f),
            currentItem = currentItem,
            exoPlayer = exoPlayer,
            imageLoader = viewModel.imageLoader,
            gifImageLoader = viewModel.gifImageLoader,
            onSwipeLeft = onSwipeLeft,
            onSwipeRight = onSwipeRight,
            onSwipeDown = onSwipeDown,
            exitingCards = exitingCards,
            onCardSizeChanged = onCardSizeChanged,
            onExitingCardFinished = onExitingCardFinished,
            onLongPress = viewModel::showMediaItemMenu,
            hideFilename = uiState.hideFilename,
            invertSwipe = invertSwipe,
            sensitivity = sensitivity,
            swipeDownAction = swipeDownAction,
            videoPlaybackSpeed = uiState.videoPlaybackSpeed,
            onSetVideoPlaybackSpeed = viewModel::setPlaybackSpeed,
            isVideoMuted = uiState.isVideoMuted,
            onToggleMute = {
                val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                viewModel.toggleMute(hasAudio)
            },
            onTap = {
                if (it.isVideo) {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                }
            },
            isPendingConversion = uiState.isCurrentItemPendingConversion,
            screenshotDeletesVideo = screenshotDeletesVideo,
            folderNameLayout = folderNameLayout,
            fullScreenSwipe = uiState.fullScreenSwipe
        )
        SpongeActionBar(
            hasPendingChanges = uiState.pendingChanges.isNotEmpty(),
            onDelete = onDeleteButton,
            onUndo = viewModel::revertLastChange,
            onSkip = onSkipButton,
            onKeep = onKeepButton,
            onProceed = viewModel::showSummarySheet
        )
    }
}

/** Decision state shown as a badge on a thumbnail. */
private enum class SpongeThumbnailStatus {
    DELETE, KEEP, SKIP, MOVE, SCREENSHOT
}

/**
 * One badge per item even when several pending changes target it (e.g.
 * screenshot + move): the most consequential decision wins, so
 * ScreenshotAndDelete reads as trash and a move outranks a plain screenshot.
 * A pending decision also outranks an earlier skip of the same item.
 */
private fun spongeThumbnailStatuses(
    pendingChanges: List<PendingChange>,
    skippedMediaIds: Set<String>
): Map<String, SpongeThumbnailStatus> {
    fun rank(status: SpongeThumbnailStatus): Int = when (status) {
        SpongeThumbnailStatus.DELETE -> 4
        SpongeThumbnailStatus.MOVE -> 3
        SpongeThumbnailStatus.KEEP -> 2
        SpongeThumbnailStatus.SCREENSHOT -> 1
        SpongeThumbnailStatus.SKIP -> 0
    }
    val statuses = mutableMapOf<String, SpongeThumbnailStatus>()
    skippedMediaIds.forEach { statuses[it] = SpongeThumbnailStatus.SKIP }
    pendingChanges.forEach { change ->
        val status = when (change.action) {
            is SwiperAction.Delete, is SwiperAction.ScreenshotAndDelete ->
                SpongeThumbnailStatus.DELETE
            is SwiperAction.Move -> SpongeThumbnailStatus.MOVE
            is SwiperAction.Keep -> SpongeThumbnailStatus.KEEP
            is SwiperAction.Screenshot -> SpongeThumbnailStatus.SCREENSHOT
        }
        val existing = statuses[change.item.id]
        if (existing == null || rank(status) > rank(existing)) {
            statuses[change.item.id] = status
        }
    }
    return statuses
}

@Composable
private fun SpongeThumbnailStrip(
    items: List<MediaItem>,
    currentIndex: Int,
    totalCount: Int,
    pendingChanges: List<PendingChange>,
    skippedMediaIds: Set<String>,
    imageLoader: ImageLoader,
    onJumpToIndex: (Int) -> Unit
) {
    if (items.isEmpty()) return
    val density = LocalDensity.current
    val reduceMotion = rememberReduceMotion()
    val statuses = remember(pendingChanges, skippedMediaIds) {
        spongeThumbnailStatuses(pendingChanges, skippedMediaIds)
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = currentIndex.coerceIn(0, items.lastIndex)
    )
    // Keep the current thumbnail in view (centred when the strip is wide
    // enough) whenever the session advances or the user jumps.
    LaunchedEffect(currentIndex, items.size, reduceMotion) {
        val target = currentIndex.coerceIn(0, items.lastIndex)
        val thumbnailPx = with(density) { 56.dp.roundToPx() }
        val viewportPx = listState.layoutInfo.viewportSize.width
        val centerOffset = ((viewportPx - thumbnailPx) / 2).coerceAtLeast(0)
        if (reduceMotion) {
            listState.scrollToItem(target, scrollOffset = -centerOffset)
        } else {
            listState.animateScrollToItem(target, scrollOffset = -centerOffset)
        }
    }
    // Virtualised: LazyRow composes only the visible window (plus a small
    // prefetch), so a month with thousands of items costs a handful of
    // thumbnails. Keys are index+id: stable when pages append, and unique
    // even if the same path somehow appears twice.
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(
            items = items,
            key = { index, item -> "$index:${item.id}" },
            contentType = { _, item -> item.isVideo }
        ) { index, item ->
            // Extracted composable with value parameters: advancing the
            // session recomposes only the thumbnails whose current/status
            // actually changed, not the whole visible window.
            SpongeThumbnail(
                item = item,
                index = index,
                totalCount = totalCount,
                isCurrent = index == currentIndex,
                status = statuses[item.id],
                imageLoader = imageLoader,
                onJumpToIndex = onJumpToIndex
            )
        }
    }
}

@Composable
private fun SpongeThumbnail(
    item: MediaItem,
    index: Int,
    totalCount: Int,
    isCurrent: Boolean,
    status: SpongeThumbnailStatus?,
    imageLoader: ImageLoader,
    onJumpToIndex: (Int) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusText = stringResource(
        when (status) {
            SpongeThumbnailStatus.DELETE -> R.string.swiper_status_delete
            SpongeThumbnailStatus.KEEP -> R.string.swiper_status_keep
            SpongeThumbnailStatus.SKIP -> R.string.swiper_status_skip
            SpongeThumbnailStatus.MOVE -> R.string.swiper_status_move
            SpongeThumbnailStatus.SCREENSHOT -> R.string.swiper_status_screenshot
            null -> R.string.swiper_status_undecided
        }
    )
    val thumbnailDescription = stringResource(
        if (isCurrent) {
            R.string.swiper_thumbnail_current_description
        } else {
            R.string.swiper_thumbnail_description
        },
        index + 1,
        totalCount,
        item.displayName,
        statusText
    )
    val thumbnailShape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            // 56dp cell: above the 48dp minimum touch target.
            .size(56.dp)
            .clip(thumbnailShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = if (isCurrent) 3.dp else 1.dp,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = thumbnailShape
            )
            .semantics(mergeDescendants = true) {
                contentDescription = thumbnailDescription
                selected = isCurrent
                role = Role.Button
            }
            .clickable(role = Role.Button) { onJumpToIndex(index) }
    ) {
        // Explicit pixel size: without it Coil may decode at the
        // source resolution for a 56dp cell. No crossfade in the
        // strip: dozens of simultaneous fades cost frames and the
        // badge/border already communicates state changes.
        val thumbnailPx = with(density) { 56.dp.roundToPx() }
        val request = remember(item.uri, context, thumbnailPx) {
            ImageRequest.Builder(context)
                .data(item.uri)
                .size(thumbnailPx, thumbnailPx)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.55f),
                        RoundedCornerShape(5.dp)
                    )
            )
        }
        if (status == SpongeThumbnailStatus.DELETE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
        }
        if (status != null) {
            val (badgeIcon, badgeColor, badgeContentColor) = when (status) {
                SpongeThumbnailStatus.DELETE -> Triple(
                    AppIcons.Filled.Delete,
                    MaterialTheme.colorScheme.error,
                    MaterialTheme.colorScheme.onError
                )
                SpongeThumbnailStatus.KEEP -> Triple(
                    AppIcons.Filled.Check,
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.onPrimary
                )
                SpongeThumbnailStatus.SKIP -> Triple(
                    AppIcons.AutoMirrored.Filled.ArrowForwardIos,
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer
                )
                SpongeThumbnailStatus.MOVE -> Triple(
                    AppIcons.AutoMirrored.Filled.DriveFileMove,
                    MaterialTheme.colorScheme.tertiary,
                    MaterialTheme.colorScheme.onTertiary
                )
                SpongeThumbnailStatus.SCREENSHOT -> Triple(
                    AppIcons.Filled.Image,
                    MaterialTheme.colorScheme.secondary,
                    MaterialTheme.colorScheme.onSecondary
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(badgeColor)
                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = badgeContentColor
                )
            }
        }
    }
}

/** Short format label from the MIME type, falling back to the file extension. */
private fun spongeFormatLabel(item: MediaItem, unknownLabel: String): String {
    val extension = item.displayName.substringAfterLast('.', "")
        .takeIf { it.length in 2..5 && it.all { char -> char.isLetterOrDigit() } }
        ?.uppercase()
    val subtype = item.mimeType.substringBefore(';').trim().lowercase()
        .substringAfter('/', "")
        .substringBefore('+')
        .removePrefix("x-")
    val fromMimeType = when (subtype) {
        "", "*", "octet-stream" -> null
        "jpeg", "pjpeg" -> "JPG"
        "matroska" -> "MKV"
        "quicktime" -> "MOV"
        "msvideo" -> "AVI"
        "3gpp" -> "3GP"
        "mpeg" -> extension ?: "MPEG"
        else -> subtype.uppercase().takeIf { label ->
            label.length in 2..8 && label.all { char -> char.isLetterOrDigit() || char == '-' }
        }
    }
    return fromMimeType ?: extension ?: unknownLabel
}

@Composable
private fun SpongeInfoRow(
    currentItem: MediaItem,
    currentIndex: Int,
    totalCount: Int
) {
    val total = totalCount.coerceAtLeast(1)
    val position = (currentIndex + 1).coerceIn(1, total)
    val sizeText = Formatters.fileSize(currentItem.size)
    val formatText = spongeFormatLabel(
        currentItem,
        stringResource(R.string.swiper_format_unknown)
    )
    val infoDescription = stringResource(
        R.string.swiper_info_description,
        sizeText,
        formatText,
        position,
        total
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = infoDescription
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Text(
                text = stringResource(R.string.swiper_info_size_format, sizeText, formatText),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Text(
                text = stringResource(R.string.swiper_position, position, total),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

private enum class SpongeActionStyle {
    DELETE, TONAL, PRIMARY
}

@Composable
private fun RowScope.SpongeActionButton(
    label: String,
    description: String,
    icon: ImageVector,
    style: SpongeActionStyle,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val dominant = style != SpongeActionStyle.TONAL
    val modifier = Modifier
        .weight(if (dominant) 1.15f else 0.85f)
        .heightIn(min = 68.dp)
        .semantics(mergeDescendants = true) {
            contentDescription = description
        }
    val contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
    when (style) {
        SpongeActionStyle.DELETE -> Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            ),
            contentPadding = contentPadding
        ) { content() }
        SpongeActionStyle.TONAL -> FilledTonalButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.filledTonalButtonColors(
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            ),
            contentPadding = contentPadding
        ) { content() }
        SpongeActionStyle.PRIMARY -> Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            contentPadding = contentPadding
        ) { content() }
    }
}

@Composable
private fun SpongeActionBar(
    hasPendingChanges: Boolean,
    onDelete: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit,
    onKeep: () -> Unit,
    onProceed: () -> Unit
) {
    val proceedDescription = stringResource(R.string.swiper_action_proceed_description)
    val proceedNoChanges = stringResource(R.string.swiper_action_proceed_no_changes)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SpongeActionButton(
                label = stringResource(R.string.swiper_action_delete),
                description = stringResource(R.string.swiper_action_delete_description),
                icon = AppIcons.Filled.Delete,
                style = SpongeActionStyle.DELETE,
                onClick = onDelete
            )
            SpongeActionButton(
                label = stringResource(R.string.swiper_action_undo),
                description = stringResource(R.string.swiper_action_undo_description),
                icon = AppIcons.AutoMirrored.Filled.Undo,
                style = SpongeActionStyle.TONAL,
                enabled = hasPendingChanges,
                onClick = onUndo
            )
            SpongeActionButton(
                label = stringResource(R.string.swiper_action_skip),
                description = stringResource(R.string.swiper_action_skip_description),
                icon = AppIcons.AutoMirrored.Filled.ArrowForwardIos,
                style = SpongeActionStyle.TONAL,
                onClick = onSkip
            )
            SpongeActionButton(
                label = stringResource(R.string.swiper_action_keep),
                description = stringResource(R.string.swiper_action_keep_description),
                icon = AppIcons.Filled.Check,
                style = SpongeActionStyle.PRIMARY,
                onClick = onKeep
            )
        }
        Button(
            onClick = onProceed,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = proceedDescription
                    if (!hasPendingChanges) {
                        stateDescription = proceedNoChanges
                    }
                },
            enabled = hasPendingChanges,
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            ),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(
                    alpha = if (hasPendingChanges) 0f else 0.5f
                )
            )
        ) {
            Icon(
                imageVector = AppIcons.Filled.Preview,
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.swiper_action_proceed),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MainContent(
    modifier: Modifier = Modifier,
    currentItem: MediaItem,
    exoPlayer: ExoPlayer,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    onSwipeLeft: (Offset, Offset) -> Unit,
    onSwipeRight: (Offset, Offset) -> Unit,
    onSwipeDown: (Offset, Offset) -> Unit,
    exitingCards: List<ExitingCard>,
    onCardSizeChanged: (IntSize) -> Unit,
    onExitingCardFinished: (Long) -> Unit,
    onLongPress: (offset: DpOffset) -> Unit,
    hideFilename: Boolean,
    invertSwipe: Boolean,
    sensitivity: SwipeSensitivity,
    swipeDownAction: SwipeDownAction,
    videoPlaybackSpeed: Float,
    onSetVideoPlaybackSpeed: (Float) -> Unit,
    isVideoMuted: Boolean,
    onToggleMute: () -> Unit,
    onTap: (MediaItem) -> Unit,
    isPendingConversion: Boolean,
    screenshotDeletesVideo: Boolean,
    folderNameLayout: FolderNameLayout,
    fullScreenSwipe: Boolean
) {
    Column(modifier) {
        if (folderNameLayout == FolderNameLayout.ABOVE) {
            FolderNameHeader(currentItem.bucketName)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                // Ghosts fly out of the card area only; clipping keeps
                // them off the thumbnail strip and the action bar.
                .clipToBounds()
        ) {
            // Keying the MediaItemCard forces a full recomposition when the item ID changes,
            // preventing stale UI issues (e.g., image not updating after skip during swiping).
            key(currentItem.id) {
                MediaItemCard(
                    item = currentItem,
                    exoPlayer = exoPlayer,
                    imageLoader = imageLoader,
                    gifImageLoader = gifImageLoader,
                    onSwipeLeft = onSwipeLeft,
                    onSwipeRight = onSwipeRight,
                    onSwipeDown = onSwipeDown,
                    onLongPress = onLongPress,
                    onCardSizeChanged = onCardSizeChanged,
                    modifier = Modifier.fillMaxSize(),
                    hideFilename = hideFilename,
                    invertSwipe = invertSwipe,
                    sensitivity = sensitivity,
                    swipeDownAction = swipeDownAction,
                    videoPlaybackSpeed = videoPlaybackSpeed,
                    onSetVideoPlaybackSpeed = onSetVideoPlaybackSpeed,
                    isVideoMuted = isVideoMuted,
                    onToggleMute = onToggleMute,
                    onTap = onTap,
                    isPendingConversion = isPendingConversion,
                    screenshotDeletesVideo = screenshotDeletesVideo,
                    fullScreenSwipe = fullScreenSwipe
                )
            }
            // Decided cards springing out above the (already live) next
            // card. Ghosts carry no pointer input and no semantics, so
            // touches and TalkBack go straight to the current card even
            // while an exit is still on screen.
            exitingCards.forEach { exiting ->
                key(exiting.token) {
                    ExitingCardGhost(
                        exiting = exiting,
                        imageLoader = imageLoader,
                        gifImageLoader = gifImageLoader,
                        modifier = Modifier.align(Alignment.Center),
                        onFinished = { onExitingCardFinished(exiting.token) }
                    )
                }
            }
        }
    }
}

/** Semantic outcome of a card exit, independent of the physical side. */
private enum class CardExitDecision { KEEP, DELETE, SKIP }

/**
 * A decided card on its way out. Purely visual: the decision was already
 * registered synchronously when this was queued.
 */
private data class ExitingCard(
    val token: Long,
    val item: MediaItem,
    val decision: CardExitDecision,
    /** Unit vector of the exit: (-1,0), (1,0) or (0,1). */
    val direction: Offset,
    /** Card offset at release (Zero for button decisions). */
    val from: Offset,
    /** Release velocity in px/s (Zero for button decisions). */
    val velocity: Offset,
    /** Size of the decided card, captured when the exit was queued. */
    val cardSizePx: IntSize,
    /** Decision threshold, so ghost rotation continues the drag curve. */
    val swipeThresholdPx: Float
)

/** Theme colours for a decision, shared by drag badge and exit ghost. */
private fun decisionColors(
    decision: CardExitDecision,
    colorScheme: ColorScheme
): Pair<Color, Color> = when (decision) {
    // Same mapping as the thumbnail-strip badges: keep = primary,
    // delete = error, skip = secondaryContainer. No pure Green/Red.
    CardExitDecision.KEEP -> colorScheme.primary to colorScheme.onPrimary
    CardExitDecision.DELETE -> colorScheme.error to colorScheme.onError
    CardExitDecision.SKIP ->
        colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
}

@Composable
private fun decisionLabel(decision: CardExitDecision): String = stringResource(
    when (decision) {
        CardExitDecision.KEEP -> R.string.swiper_action_keep
        CardExitDecision.DELETE -> R.string.swiper_action_delete
        CardExitDecision.SKIP -> R.string.swiper_action_skip
    }
)

@Composable
private fun decisionIcon(decision: CardExitDecision): ImageVector = when (decision) {
    CardExitDecision.KEEP -> AppIcons.Filled.Check
    CardExitDecision.DELETE -> AppIcons.Filled.Delete
    CardExitDecision.SKIP -> AppIcons.AutoMirrored.Filled.ArrowForwardIos
}

/** Pill badge naming the pending decision (Keep / Delete / Skip). */
@Composable
private fun DecisionBadge(
    decision: CardExitDecision,
    modifier: Modifier = Modifier
) {
    val (containerColor, contentColor) = decisionColors(decision, MaterialTheme.colorScheme)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = decisionIcon(decision),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = decisionLabel(decision),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ExitingCardGhost(
    exiting: ExitingCard,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit
) {
    val density = LocalDensity.current
    val cardSizePx = exiting.cardSizePx
    val offset = remember(exiting.token) {
        Animatable(exiting.from, Offset.VectorConverter)
    }
    var containerSizePx by remember { mutableStateOf(IntSize.Zero) }
    // The ghost is centred in the card area; measure that area through a
    // full-size spacer behind it so the exit target clears the edge.
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { containerSizePx = it.size }
        )
        LaunchedEffect(exiting.token, containerSizePx) {
            if (containerSizePx == IntSize.Zero) return@LaunchedEffect
            val target = Offset(
                x = exiting.direction.x *
                    (containerSizePx.width / 2f + cardSizePx.width / 2f + 48f),
                y = exiting.direction.y *
                    (containerSizePx.height / 2f + cardSizePx.height / 2f + 48f)
            )
            // Spring out with the release velocity (capped so a fling
            // cannot make the card teleport), keeping the drag direction.
            val initialVelocity = Offset(
                x = exiting.velocity.x.coerceIn(-3000f, 3000f),
                y = exiting.velocity.y.coerceIn(-3000f, 3000f)
            )
            offset.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = 650f
                ),
                initialVelocity = initialVelocity
            )
            onFinished()
        }
        val (decisionColor, _) = decisionColors(exiting.decision, MaterialTheme.colorScheme)
        val cardWidthDp = with(density) { cardSizePx.width.toDp() }
        val cardHeightDp = with(density) { cardSizePx.height.toDp() }
        Box(
            modifier = modifier
                .then(
                    if (cardSizePx.width > 0 && cardSizePx.height > 0) {
                        Modifier.size(cardWidthDp, cardHeightDp)
                    } else {
                        Modifier.fillMaxSize().padding(8.dp)
                    }
                )
                .graphicsLayer {
                    translationX = offset.value.x
                    translationY = offset.value.y
                    rotationZ = SwipeDragMath.rotationDegrees(
                        offset.value.x,
                        exiting.swipeThresholdPx
                    )
                }
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                    MaterialTheme.shapes.medium
                )
                .clearAndSetSemantics { }
        ) {
            val loader = if (exiting.item.mimeType == "image/gif") {
                gifImageLoader
            } else {
                imageLoader
            }
            // Static image even for videos (Coil extracts a frame, as in
            // the thumbnail strip): the ExoPlayer already belongs to the
            // next card, so the ghost must not touch it.
            val ghostContext = LocalContext.current
            val ghostRequest = remember(exiting.item.uri, ghostContext, cardSizePx) {
                ImageRequest.Builder(ghostContext)
                    .data(exiting.item.uri)
                    .apply {
                        if (cardSizePx.width > 0 && cardSizePx.height > 0) {
                            size(cardSizePx.width, cardSizePx.height)
                        }
                    }
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = ghostRequest,
                imageLoader = loader,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                alignment = Alignment.Center
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(decisionColor.copy(alpha = 0.18f))
            )
            DecisionBadge(
                decision = exiting.decision,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun FolderNameHeader(folderName: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
    ) {
        Text(
            text = folderName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            textAlign = TextAlign.Center
        )
    }
}


@Composable
private fun FolderContextMenu(
    folderMenuState: FolderMenuState,
    targetFavorites: Set<String>,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    if (folderMenuState is FolderMenuState.Visible) {
        val isFavorite = folderMenuState.folderPath in targetFavorites
        AppDropdownMenu(
            expanded = true,
            onDismissRequest = onDismiss,
            offset = folderMenuState.pressOffset
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.rename)) },
                onClick = {
                    onRename(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(AppIcons.Filled.Edit, null) }
            )
            DropdownMenuItem(
                text = { Text(if (isFavorite) stringResource(R.string.unfavorite) else stringResource(R.string.favorite)) },
                onClick = {
                    onToggleFavorite(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(AppIcons.Filled.Star, null) }
            )
            AppMenuDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.remove_from_bar), color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onRemove(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(AppIcons.Filled.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) }
            )
        }
    }
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(size.toDouble()) / log10(1024.0)).toInt()
    val formatter = DecimalFormat("#,##0.#")
    return formatter.format(size / 1024.0.pow(digitGroups.toDouble())) + " " + units[digitGroups]
}

@Composable
private fun MediaItemContextMenu(
    isVisible: Boolean,
    menuOffset: DpOffset,
    currentItem: MediaItem?,
    isPendingConversion: Boolean,
    exoPlayer: ExoPlayer,
    onDismiss: () -> Unit,
    onScreenshot: (Long) -> Unit,
    onMoveToEdit: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit
) {
    val appContext = LocalContext.current
    val copiedString = stringResource(R.string.filename_copied)

    if (isVisible && currentItem != null) {
        AppDropdownMenu(
            expanded = true,
            onDismissRequest = onDismiss,
            offset = menuOffset
        ) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            currentItem.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.file_size_label, formatFileSize(currentItem.size)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                onClick = {
                    val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Filename", currentItem.displayName)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(appContext, copiedString, Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            )
            AppMenuDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.move_to_to_edit)) },
                leadingIcon = { Icon(AppIcons.Filled.Edit, null) },
                onClick = onMoveToEdit
            )
            if (currentItem.isVideo) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.screenshot)) },
                    leadingIcon = { Icon(AppIcons.Filled.Image, null) },
                    onClick = {
                        val timestampMicros = exoPlayer.currentPosition * 1000
                        onScreenshot(timestampMicros)
                    },
                    enabled = !isPendingConversion
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.share)) },
                onClick = onShare,
                leadingIcon = { Icon(AppIcons.Filled.Share, null) }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.open_with)) },
                onClick = onOpen,
                leadingIcon = { Icon(AppIcons.AutoMirrored.Filled.OpenInNew, null) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlBar(
    isExpanded: Boolean,
    showExpandButton: Boolean,
    hasPendingChanges: Boolean,
    isSkipButtonHidden: Boolean,
    onToggleExpansion: () -> Unit,
    onCreateNewAlbum: () -> Unit,
    onShowSummary: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                positioning = TooltipAnchorPosition.Above,
                spacingBetweenTooltipAndAnchor = 4.dp
            ),
            tooltip = { PlainTooltip { Text(stringResource(R.string.add_target_folder)) } },
            state = rememberTooltipState()
        ) {
            IconButton(onClick = onCreateNewAlbum) {
                Icon(AppIcons.Filled.CreateNewFolder, stringResource(R.string.add_target_folder))
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = hasPendingChanges) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        positioning = TooltipAnchorPosition.Above,
                        spacingBetweenTooltipAndAnchor = 4.dp
                    ),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.review_changes)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = onShowSummary) {
                        Icon(AppIcons.Filled.Preview, stringResource(R.string.review_changes))
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            AnimatedVisibility(visible = !isSkipButtonHidden) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        positioning = TooltipAnchorPosition.Above,
                        spacingBetweenTooltipAndAnchor = 4.dp
                    ),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.skip_item)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = onSkip) {
                        Icon(AppIcons.AutoMirrored.Filled.ArrowForwardIos, stringResource(R.string.skip_item))
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            AnimatedVisibility(visible = hasPendingChanges) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        positioning = TooltipAnchorPosition.Above,
                        spacingBetweenTooltipAndAnchor = 4.dp
                    ),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.undo_last_action)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = onUndo) {
                        Icon(AppIcons.AutoMirrored.Filled.Undo, stringResource(R.string.undo_last_action))
                    }
                }
            }
        }

        if (showExpandButton) {
            val rotationAngle by animateFloatAsState(
                targetValue = if (isExpanded) 180f else 0f,
                label = "expand_icon_rotation"
            )
            val contentDesc = if (isExpanded) stringResource(R.string.collapse) else stringResource(R.string.expand)
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    positioning = TooltipAnchorPosition.Above,
                    spacingBetweenTooltipAndAnchor = 4.dp
                ),
                tooltip = { PlainTooltip { Text(contentDesc) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onToggleExpansion) {
                    Icon(
                        imageVector = AppIcons.Filled.KeyboardArrowUp,
                        contentDescription = contentDesc,
                        modifier = Modifier.rotate(rotationAngle)
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.width(48.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BottomFolderBar(
    targetFolders: List<Pair<String, String>>,
    compactFoldersView: Boolean,
    isFolderBarExpanded: Boolean,
    onSetExpanded: (Boolean) -> Unit,
    currentTheme: AppTheme,
    useLegacyFolderIcons: Boolean,
    pendingChangesCount: Int,
    currentItem: MediaItem?,
    targetFavorites: Set<String>,
    isSkipButtonHidden: Boolean,
    onSelectFolder: (String) -> Unit,
    onLongPressFolder: (String, DpOffset) -> Unit,
    onCreateNewAlbum: () -> Unit,
    onToggleExpansion: () -> Unit,
    onShowSummary: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit,
    layout: FolderBarLayout,
    folderName: String?
) {
    BoxWithConstraints {
        val containerWidth = this.maxWidth
        val containerHeight = this.maxHeight
        val folderCount = targetFolders.size
        val chipWidth = if (compactFoldersView) 60.dp else 85.dp
        val chipHeight = if (compactFoldersView) 70.dp else 100.dp
        val chipSpacingHorizontal = 8.dp
        val chipSpacingVertical = 4.dp // From FlowRow verticalArrangement

        val gridHorizontalPadding = 16.dp * 2
        val availableWidthForGrid = containerWidth - gridHorizontalPadding
        val maxChipsPerLine = (availableWidthForGrid / (chipWidth + chipSpacingHorizontal)).toInt().coerceAtLeast(1)

        val singleRowHeight = chipHeight + (chipSpacingVertical * 2)
        val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)

        val numChipsInOneFlowRowLine = (availableWidthForGrid / (chipWidth + chipSpacingHorizontal)).toInt().coerceAtLeast(1)
        val estimatedTotalRowsForFlowRow = (folderCount + numChipsInOneFlowRowLine - 1) / numChipsInOneFlowRowLine
        val estimatedFlowRowContentHeight = (chipHeight * estimatedTotalRowsForFlowRow) + (chipSpacingVertical * (estimatedTotalRowsForFlowRow - 1)) + (contentPadding.calculateTopPadding().value + contentPadding.calculateBottomPadding().value).dp
        val showExpandButton = folderCount > maxChipsPerLine

        LaunchedEffect(folderCount, maxChipsPerLine, layout, isFolderBarExpanded, showExpandButton) {
            if (isFolderBarExpanded && !showExpandButton) {
                onSetExpanded(false)
            }
        }

        val isAmoled = currentTheme == AppTheme.AMOLED
        val barColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.surfaceContainerLow
        val barElevation = if (isAmoled) 0.dp else 2.dp

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = barColor,
            tonalElevation = barElevation
        ) {
            Column(
                modifier = Modifier
                    .animateContentSize()
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (folderName != null) {
                    FolderNameHeader(folderName)
                }

                ControlBar(
                    isExpanded = isFolderBarExpanded,
                    showExpandButton = showExpandButton,
                    hasPendingChanges = pendingChangesCount > 0,
                    isSkipButtonHidden = isSkipButtonHidden,
                    onToggleExpansion = onToggleExpansion,
                    onCreateNewAlbum = onCreateNewAlbum,
                    onShowSummary = onShowSummary,
                    onUndo = onUndo,
                    onSkip = onSkip
                )

                if (targetFolders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val maxContainerHeight = containerHeight * 0.4f

                    when (layout) {
                        FolderBarLayout.HORIZONTAL -> {
                            if (!isFolderBarExpanded) {
                                LazyRow(
                                    modifier = Modifier
                                        .height(singleRowHeight)
                                        .fillMaxWidth(),
                                    contentPadding = contentPadding,
                                    horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally)
                                ) {
                                    items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                        FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                    }
                                }
                            } else {
                                val flowRowWouldOverflowMaxContainerHeight = estimatedFlowRowContentHeight > maxContainerHeight
                                if (!flowRowWouldOverflowMaxContainerHeight) {
                                    FlowRow(
                                        modifier = Modifier
                                            .heightIn(min = singleRowHeight, max = maxContainerHeight)
                                            .fillMaxWidth()
                                            .padding(contentPadding),
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        targetFolders.forEach { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                } else {
                                    val maxRowsInHorizontalGrid = (maxContainerHeight / (chipHeight + chipSpacingVertical)).toInt().coerceAtLeast(1)
                                    LazyHorizontalGrid(
                                        rows = GridCells.Fixed(maxRowsInHorizontalGrid),
                                        modifier = Modifier
                                            .heightIn(min = singleRowHeight, max = maxContainerHeight)
                                            .fillMaxWidth(),
                                        contentPadding = contentPadding,
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                }
                            }
                        }
                        FolderBarLayout.VERTICAL -> {
                            if (!isFolderBarExpanded) {
                                Box(
                                    modifier = Modifier
                                        .height(singleRowHeight)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(contentPadding),
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        targetFolders.forEach { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                }
                            } else {
                                val minColumnsInExpandedGrid = maxChipsPerLine.coerceAtLeast(1)
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(minColumnsInExpandedGrid),
                                    modifier = Modifier
                                        .heightIn(min = singleRowHeight, max = maxContainerHeight)
                                        .fillMaxWidth(),
                                    contentPadding = contentPadding,
                                    horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                ) {
                                    items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                        FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun FolderChipWrapper(
    currentItem: MediaItem?,
    compactFoldersView: Boolean,
    isFavorite: Boolean,
    useLegacyFolderIcons: Boolean,
    folderId: String,
    folderName: String,
    onSelectFolder: (String) -> Unit,
    onLongPressFolder: (String, DpOffset) -> Unit
) {
    val isEnabled = remember(currentItem?.id, folderId) {
        val currentItemPath = currentItem?.id ?: return@remember true
        val parentDirectory = try {
            File(currentItemPath).parent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        parentDirectory != folderId
    }

    val chipHeight = if (compactFoldersView) 70.dp else 100.dp
    val chipWidth = if (compactFoldersView) 60.dp else 85.dp
    val iconSize = if (compactFoldersView) 28.dp else 40.dp
    val density = LocalDensity.current
    var globalPosition by remember { mutableStateOf(Offset.Zero) }
    FolderChip(
        modifier = Modifier.onGloballyPositioned {
            globalPosition = it.localToWindow(Offset.Zero)
        },
        name = folderName,
        isFavorite = isFavorite,
        onClick = { onSelectFolder(folderId) },
        onLongClick = { pressOffset ->
            val absolutePressOffset = globalPosition + pressOffset
            val dpOffset = with(density) {
                DpOffset(absolutePressOffset.x.toDp(), absolutePressOffset.y.toDp())
            }
            onLongPressFolder(folderId, dpOffset)
        },
        chipWidth = chipWidth,
        chipHeight = chipHeight,
        iconSize = iconSize,
        useLegacyIcon = useLegacyFolderIcons,
        isCompact = compactFoldersView,
        isEnabled = isEnabled
    )
}

@Composable
private fun FolderChip(
    modifier: Modifier = Modifier,
    name: String,
    onClick: () -> Unit,
    onLongClick: (Offset) -> Unit,
    isFavorite: Boolean,
    chipWidth: Dp,
    chipHeight: Dp,
    iconSize: Dp,
    useLegacyIcon: Boolean,
    isCompact: Boolean,
    isEnabled: Boolean = true
) {
    val alpha = if (isEnabled) 1f else 0.5f
    val color = MaterialTheme.colorScheme.secondaryContainer
    val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    val textStyle = if (isCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    Column(
        modifier = modifier
            .width(chipWidth)
            .height(chipHeight)
            .graphicsLayer(alpha = alpha)
            .pointerInput(onClick, onLongClick, isEnabled) {
                detectTapGestures(
                    onLongPress = { offset -> onLongClick(offset) },
                    onTap = { if (isEnabled) onClick() }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                if (useLegacyIcon) {
                    Text(
                        text = name
                            .take(1)
                            .uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor
                    )
                } else {
                    Icon(
                        imageVector = AppIcons.Filled.Folder,
                        contentDescription = name,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize * 0.6f)
                    )
                }
            }
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (4).dp, y = (4).dp)
                        .size(iconSize / 2.2f),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(color = Color.Black.copy(alpha = 0.4f))
                    }
                    Icon(
                        imageVector = AppIcons.Filled.Star,
                        contentDescription = stringResource(R.string.favorite),
                        tint = Color.White,
                        modifier = Modifier.size(iconSize / 3.5f)
                    )
                }
            }
        }
        Text(
            text = name,
            style = textStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaItemCard(
    item: MediaItem,
    exoPlayer: ExoPlayer,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    onSwipeLeft: (Offset, Offset) -> Unit,
    onSwipeRight: (Offset, Offset) -> Unit,
    onSwipeDown: (Offset, Offset) -> Unit,
    onLongPress: (offset: DpOffset) -> Unit,
    onTap: (MediaItem) -> Unit,
    onCardSizeChanged: (IntSize) -> Unit,
    modifier: Modifier = Modifier,
    hideFilename: Boolean = false,
    invertSwipe: Boolean = false,
    sensitivity: SwipeSensitivity,
    swipeDownAction: SwipeDownAction,
    videoPlaybackSpeed: Float,
    onSetVideoPlaybackSpeed: (Float) -> Unit,
    isVideoMuted: Boolean,
    onToggleMute: () -> Unit,
    isPendingConversion: Boolean,
    screenshotDeletesVideo: Boolean,
    fullScreenSwipe: Boolean
) {
    val density = LocalDensity.current
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // 1:1 drag: the offset is snapped to the finger on every move, with
    // no tween chasing it (the old 150ms tween made the card lag behind
    // the finger like elastic). Springs are only for release: elastic
    // return below threshold, and the exit ghost above it.
    // Drag position is plain snapshot state written synchronously on
    // every pointer move (no coroutine per event) and read only in
    // graphicsLayer/draw/derivedStateOf, so dragging never recomposes
    // the card. The Animatable exists only for the spring-back after
    // release; it is synced to the drag position at that point.
    val dragOffsetState = remember { mutableStateOf(Offset.Zero) }
    val springOffset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isSpringingBack by remember { mutableStateOf(false) }
    var returnJob by remember { mutableStateOf<Job?>(null) }

    fun displayOffset(): Offset =
        if (isSpringingBack) springOffset.value else dragOffsetState.value

    // Light entrance for the next card (scale/fade), skipped entirely
    // under reduce-motion.
    val entrance = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(item.id) {
        scale = 1f
        panOffset = Offset.Zero
        if (!reduceMotion && entrance.value < 1f) {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    // Filename pill: shown per item, fades after ~3s so it stops
    // covering content. The card is keyed by item id, so fast
    // swipe/undo/skip disposes this effect with the old card and the
    // next item starts visible; a tap or an aborted (spring-back)
    // drag bumps the token to reveal it briefly again. The pill has
    // no pointer input of its own, so drags starting exactly on it
    // reach the card/stage detector unchanged.
    var filenameVisible by remember(item.id) { mutableStateOf(true) }
    // Holder read only via snapshotFlow, never in composition, so a
    // reveal on tap/aborted swipe does not recompose the whole card
    // on the spring-back/playback frame.
    val filenameRevealToken = remember(item.id) { mutableIntStateOf(0) }
    LaunchedEffect(item.id, hideFilename) {
        snapshotFlow { filenameRevealToken.intValue }.collectLatest {
            if (hideFilename) {
                filenameVisible = false
            } else {
                filenameVisible = true
                delay(FilenamePillTiming.DISPLAY_MS)
                filenameVisible = false
            }
        }
    }
    val swipeThreshold = when (sensitivity) {
        SwipeSensitivity.LOW -> with(density) { 60.dp.toPx() }
        SwipeSensitivity.MEDIUM -> with(density) { 80.dp.toPx() }
        SwipeSensitivity.HIGH -> with(density) { 140.dp.toPx() }
    }
    // Make swipe down slightly easier to trigger than horizontal swipes
    val swipeDownThreshold = swipeThreshold * 0.8f

    // Pinch scale/pan are read directly in graphicsLayer below. Routing
    // them through 150ms tweens made the image chase the fingers and
    // recomposed the card on every transform event.

    // Colori derivati dalla stessa SwipeMapping che decide l'azione:
    // affordance e comportamento non possono divergere. Theme colours
    // only (primary/error/...), never pure Green/Red.
    val leftDecision = SwipeMapping.swipeAction(SwipeDirection.LEFT, invertSwipe)
    val rightDecision = SwipeMapping.swipeAction(SwipeDirection.RIGHT, invertSwipe)
    fun exitDecision(decision: SwiperDecision): CardExitDecision = when (decision) {
        SwiperDecision.KEEP -> CardExitDecision.KEEP
        SwiperDecision.DELETE -> CardExitDecision.DELETE
    }
    val leftExitDecision = exitDecision(leftDecision)
    val rightExitDecision = exitDecision(rightDecision)
    val colorScheme = MaterialTheme.colorScheme
    val (keepColor, deleteColor, skipColor) = remember(colorScheme) {
        Triple(
            decisionColors(CardExitDecision.KEEP, colorScheme).first,
            decisionColors(CardExitDecision.DELETE, colorScheme).first,
            decisionColors(CardExitDecision.SKIP, colorScheme).first
        )
    }
    fun colorFor(decision: CardExitDecision): Color = when (decision) {
        CardExitDecision.KEEP -> keepColor
        CardExitDecision.DELETE -> deleteColor
        CardExitDecision.SKIP -> skipColor
    }
    val leftColor = colorFor(leftExitDecision)
    val rightColor = colorFor(rightExitDecision)
    // Swipe-down feedback: tertiary for move-to-edit (matching the
    // thumbnail move badge), secondaryContainer for skip/other actions.
    val downFeedbackColor = if (swipeDownAction == SwipeDownAction.MOVE_TO_EDIT) {
        colorScheme.tertiary
    } else {
        skipColor
    }

    fun horizontalProgress(offset: Offset): Float =
        SwipeDragMath.smoothProgress(abs(offset.x) / swipeThreshold)

    fun downProgress(offset: Offset): Float =
        if (swipeDownAction != SwipeDownAction.NONE) {
            SwipeDragMath.smoothProgress(offset.y / swipeDownThreshold)
        } else {
            0f
        }

    // The badge names the decision the current drag would take if
    // released past threshold; swipe-down only badges Skip, the one
    // instant decision (share/open/move show gradient feedback only,
    // so the badge never promises an outcome that has not happened).
    fun decisionFor(offset: Offset): CardExitDecision? {
        val horizontal = horizontalProgress(offset)
        val down = downProgress(offset)
        return when {
            offset.x < 0f && horizontal >= down -> leftExitDecision
            offset.x > 0f && horizontal >= down -> rightExitDecision
            offset.y > 0f && swipeDownAction == SwipeDownAction.SKIP_ITEM ->
                CardExitDecision.SKIP
            else -> null
        }
    }

    fun progressFor(decision: CardExitDecision, offset: Offset): Float =
        if (decision == CardExitDecision.SKIP) downProgress(offset)
        else horizontalProgress(offset)

    // Derived, not read directly: composition only reruns when the
    // decision itself flips, not on every drag offset change. The
    // continuous feedback (translation, border, gradient, badge
    // alpha/scale) reads the offset in graphicsLayer/draw instead.
    val dragDecision by remember(
        leftExitDecision, rightExitDecision, swipeDownAction,
        swipeThreshold, swipeDownThreshold
    ) {
        derivedStateOf { decisionFor(displayOffset()) }
    }
    var cardGlobalPosition by remember { mutableStateOf(Offset.Zero) }
    var stageGlobalPosition by remember { mutableStateOf(Offset.Zero) }

    fun springBack(velocity: Offset) {
        returnJob?.cancel()
        if (reduceMotion) {
            isSpringingBack = false
            dragOffsetState.value = Offset.Zero
            return
        }
        // Sync the Animatable to wherever the card currently is (drag
        // release point, or mid-spring if re-triggered), then hand the
        // display over to it until it settles.
        val start = displayOffset()
        returnJob = scope.launch {
            springOffset.snapTo(start)
            isSpringingBack = true
            springOffset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = 520f
                ),
                initialVelocity = Offset(
                    x = velocity.x.coerceIn(-4000f, 4000f),
                    y = velocity.y.coerceIn(-4000f, 4000f)
                )
            )
            dragOffsetState.value = Offset.Zero
            isSpringingBack = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp)
    ) {
        val maxCardWidth = this.maxWidth * 0.98f
        val maxCardHeight = this.maxHeight * 0.9f
        val cardAspectRatio = if (item.height > 0 && item.width > 0) {
            item.width.toFloat() / item.height.toFloat()
        } else {
            1.0f
        }
        val widthByHeight = maxCardHeight * cardAspectRatio
        val heightByWidth = maxCardWidth / cardAspectRatio
        val (cardWidth, cardHeight) = if (widthByHeight <= maxCardWidth) widthByHeight to maxCardHeight else maxCardWidth to heightByWidth
        // Remembered request bounded to the card size: rebuilding it on
        // every recomposition (and decoding at source resolution) was
        // pure waste on the drag path.
        val cardContext = LocalContext.current
        val cardWidthPx = with(density) { cardWidth.roundToPx() }.coerceAtLeast(1)
        val cardHeightPx = with(density) { cardHeight.roundToPx() }.coerceAtLeast(1)
        val imageRequest = remember(item.uri, cardContext, cardWidthPx, cardHeightPx, reduceMotion) {
            ImageRequest.Builder(cardContext)
                .data(item.uri)
                .size(cardWidthPx, cardHeightPx)
                // Reduce-motion gated (N3), like entrance/ghost/spring.
                .crossfade(!reduceMotion)
                .build()
        }

        // Card size via rememberUpdatedState, NOT pointerInput keys
        // (R7): rotation/resize changed cardWidth/cardHeight, which
        // cancelled the gesture detector mid-drag and left the card
        // stuck translated with its decision badge showing. The size
        // is only read for the pinch pan clamp, so the live value is
        // exactly what the clamp wants. The finally resets the drag
        // offset if the detector is cancelled for any other reason
        // (key change, disposal) instead of leaving it offset.
        val currentCardWidth by rememberUpdatedState(cardWidth)
        val currentCardHeight by rememberUpdatedState(cardHeight)
        val gestureModifier = Modifier.pointerInput(
            item.id,
            swipeDownAction,
            invertSwipe,
            sensitivity,
            fullScreenSwipe
        ) {
          try {
            forEachGesture {
                coroutineScope {
                    awaitPointerEventScope {
                        var wasDragging = false
                        var wasTransforming = false
                        var wasPanning = false
                        var lastPanPosition: Offset? = null
                        var longPressFired = false
                        val velocityTracker = VelocityTracker()
                        val down = awaitFirstDown(requireUnconsumed = true)
                        returnJob?.cancel()
                        // Synchronous accumulator for the release
                        // decision, seeded from the displayed offset at
                        // touch-down (freezing any spring-back there).
                        var dragAccum = displayOffset()
                        val dragStartOffset = dragAccum
                        var dragAxis: SwipeDragAxis? = null
                        var dragSign = 1f
                        var dragAnchorDistance = viewConfiguration.touchSlop
                        dragOffsetState.value = dragAccum
                        isSpringingBack = false
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        // With the stage-wide detector a drag may start
                        // in the gutters beside the card and still
                        // decide exactly like a card-start drag. Tap
                        // and long-press stay card-only, so touching
                        // empty background cannot toggle/unzoom/open
                        // the menu by accident.
                        val startsInsideCard = if (!fullScreenSwipe) {
                            true
                        } else {
                            val visualScale = scale.coerceAtLeast(1f)
                            val visualOffset =
                                if (scale > 1f) panOffset else dragStartOffset
                            SwipeGestureArea.startsInsideCenteredCard(
                                x = down.position.x,
                                y = down.position.y,
                                stageWidth = size.width.toFloat(),
                                stageHeight = size.height.toFloat(),
                                cardWidth = currentCardWidth.toPx() * visualScale,
                                cardHeight = currentCardHeight.toPx() * visualScale,
                                cardOffsetX = visualOffset.x,
                                cardOffsetY = visualOffset.y
                            )
                        }
                        val longPressJob = if (startsInsideCard) {
                            launch {
                                delay(viewConfiguration.longPressTimeoutMillis)
                                longPressFired = true
                                if (scale > 1f) {
                                    scale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    val gestureOrigin = if (fullScreenSwipe) {
                                        stageGlobalPosition
                                    } else {
                                        cardGlobalPosition
                                    }
                                    val dpOffset = with(density) {
                                        DpOffset(
                                            gestureOrigin.x.toDp() +
                                                down.position.x.toDp(),
                                            gestureOrigin.y.toDp() +
                                                down.position.y.toDp()
                                        )
                                    }
                                    onLongPress(dpOffset)
                                }
                            }
                        } else {
                            null
                        }

                        do {
                            val event = awaitPointerEvent()
                            val anyPressed = event.changes.any { it.pressed }
                            // System ACTION_CANCEL never reaches here as
                            // a release: Compose cancels this pointer
                            // scope, so the decision code below cannot
                            // run and the finally resets the offset.
                            if (event.changes.size > 1) {
                                longPressJob?.cancel()
                                wasTransforming = true
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val newScale = scale * zoom

                                if (newScale < 1f) {
                                    scale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    scale = newScale.coerceIn(1f, 5f)
                                    if (scale > 1f) {
                                        val xMax = (currentCardWidth.toPx() * (scale - 1)) / 2
                                        val yMax = (currentCardHeight.toPx() * (scale - 1)) / 2
                                        panOffset = Offset(
                                            x = (panOffset.x + pan.x * scale).coerceIn(-xMax, xMax),
                                            y = (panOffset.y + pan.y * scale).coerceIn(-yMax, yMax)
                                        )
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            } else if (!wasTransforming) {
                                val change = event.changes.first()
                                velocityTracker.addPosition(
                                    change.uptimeMillis,
                                    change.position
                                )

                                val cumulativeFromDown =
                                    change.position - down.position
                                if (maxOf(
                                        kotlin.math.abs(cumulativeFromDown.x),
                                        kotlin.math.abs(cumulativeFromDown.y)
                                    ) > viewConfiguration.touchSlop
                                ) {
                                    // Movement past slop is a drag/pan,
                                    // never a long press — including a
                                    // mostly-vertical drag that cannot
                                    // lock when swipe-down is disabled.
                                    longPressJob?.cancel()
                                }
                                if (scale > 1f && !longPressFired) {
                                    // Zoomed one-finger pan: move the
                                    // image, clamped like pinch pan.
                                    // Release must not read as tap/unzoom.
                                    val previous = lastPanPosition
                                    if (previous != null &&
                                        maxOf(
                                            kotlin.math.abs(cumulativeFromDown.x),
                                            kotlin.math.abs(cumulativeFromDown.y)
                                        ) > viewConfiguration.touchSlop
                                    ) {
                                        wasPanning = true
                                        val delta = change.position - previous
                                        val xMax = (currentCardWidth.toPx() *
                                            (scale - 1f)) / 2f
                                        val yMax = (currentCardHeight.toPx() *
                                            (scale - 1f)) / 2f
                                        panOffset = Offset(
                                            x = (panOffset.x + delta.x)
                                                .coerceIn(-xMax, xMax),
                                            y = (panOffset.y + delta.y)
                                                .coerceIn(-yMax, yMax)
                                        )
                                        change.consume()
                                    }
                                    lastPanPosition = change.position
                                } else if (scale <= 1f && !longPressFired) {
                                    // Cumulative movement from touch-down,
                                    // not this event's delta. The old
                                    // per-event touch-slop test discarded
                                    // every small movement of a slow drag
                                    // and then added only the first larger
                                    // event: exactly the step-like motion
                                    // Nicola felt. Lock the dominant axis
                                    // once, then map finger position 1:1.
                                    val cumulative = change.position - down.position
                                    if (dragAxis == null) {
                                        dragAxis = SwipeDragMath.axisFor(
                                            cumulativeX = cumulative.x,
                                            cumulativeY = cumulative.y,
                                            touchSlop = viewConfiguration.touchSlop,
                                            verticalEnabled =
                                                swipeDownAction != SwipeDownAction.NONE
                                        )
                                        dragAxis?.let { axis ->
                                            dragSign = if (
                                                (axis == SwipeDragAxis.HORIZONTAL &&
                                                    cumulative.x < 0f) ||
                                                (axis == SwipeDragAxis.VERTICAL &&
                                                    cumulative.y < 0f)
                                            ) -1f else 1f
                                            dragAnchorDistance = kotlin.math.abs(
                                                if (axis == SwipeDragAxis.HORIZONTAL) {
                                                    cumulative.x
                                                } else {
                                                    cumulative.y
                                                }
                                            )
                                            longPressJob?.cancel()
                                            wasDragging = true
                                        }
                                    }
                                    when (dragAxis) {
                                        SwipeDragAxis.HORIZONTAL -> {
                                            dragAccum = Offset(
                                                x = dragStartOffset.x +
                                                    SwipeDragMath.displacement(
                                                        cumulative.x,
                                                        dragSign,
                                                        dragAnchorDistance
                                                    ),
                                                y = dragStartOffset.y
                                            )
                                            dragOffsetState.value = dragAccum
                                            change.consume()
                                        }
                                        SwipeDragAxis.VERTICAL -> {
                                            dragAccum = Offset(
                                                x = dragStartOffset.x,
                                                y = (dragStartOffset.y +
                                                    SwipeDragMath.displacement(
                                                        cumulative.y,
                                                        dragSign,
                                                        dragAnchorDistance
                                                    )).coerceAtLeast(0f)
                                            )
                                            dragOffsetState.value = dragAccum
                                            change.consume()
                                        }
                                        null -> Unit
                                    }
                                }
                            }
                        } while (anyPressed)

                        longPressJob?.cancel()
                        val releaseVelocity = velocityTracker.calculateVelocity()
                            .let { Offset(it.x, it.y) }

                        if (wasDragging) {
                            // Relative to touch-down on the locked axis:
                            // catching a springing-back card, pinching
                            // after a drag, or a system cancel can
                            // never record a decision.
                            when (SwipeDragMath.releaseOutcome(
                                axis = dragAxis,
                                deltaX = dragAccum.x - dragStartOffset.x,
                                deltaY = dragAccum.y - dragStartOffset.y,
                                thresholdPx = swipeThreshold,
                                downThresholdPx = swipeDownThreshold,
                                wasTransforming = wasTransforming,
                                wasCancelled = false
                            )) {
                                SwipeDragMath.ReleaseOutcome.LEFT -> {
                                    onSwipeLeft(dragAccum, releaseVelocity)
                                    // If the ViewModel advanced, this card
                                    // instance is disposed (key change) and
                                    // the ghost carries the exit; if it
                                    // rejected the decision (e.g. applying
                                    // changes), spring back instead of
                                    // leaving the card stuck offset.
                                    springBack(releaseVelocity)
                                }
                                SwipeDragMath.ReleaseOutcome.RIGHT -> {
                                    onSwipeRight(dragAccum, releaseVelocity)
                                    springBack(releaseVelocity)
                                }
                                SwipeDragMath.ReleaseOutcome.DOWN -> {
                                    onSwipeDown(dragAccum, releaseVelocity)
                                    springBack(releaseVelocity)
                                }
                                SwipeDragMath.ReleaseOutcome.NONE -> {
                                    springBack(releaseVelocity)
                                    // Aborted swipe: show the name
                                    // briefly again on the same item.
                                    if (!hideFilename) {
                                        filenameRevealToken.intValue++
                                    }
                                }
                            }
                        } else if (!wasTransforming &&
                            !wasPanning && !longPressFired
                        ) {
                            if (dragAccum != Offset.Zero) {
                                springBack(releaseVelocity)
                            }
                            if (startsInsideCard) {
                                if (!hideFilename) {
                                    filenameRevealToken.intValue++
                                }
                                if (scale > 1f) {
                                    scale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    onTap(item)
                                }
                            }
                        }
                    }
                }
            }
          } finally {
            dragOffsetState.value = Offset.Zero
            isSpringingBack = false
          }
        }

        // Non-gesture alternative for TalkBack / switch access: the same
        // keep/delete decisions as custom accessibility actions, labelled
        // by outcome (respecting invertSwipe) instead of direction.
        val deleteLabel = stringResource(R.string.delete)
        val keepLabel = stringResource(R.string.keep)
        val swipeDownLabel = stringResource(R.string.swipe_down_action_title)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (fullScreenSwipe) {
                        Modifier.onGloballyPositioned {
                            stageGlobalPosition = it.localToWindow(Offset.Zero)
                        }
                    } else {
                        Modifier
                    }
                )
                .semantics {
                    contentDescription = item.displayName
                    customActions = buildList {
                        add(CustomAccessibilityAction(if (leftDecision == SwiperDecision.KEEP) keepLabel else deleteLabel) { onSwipeLeft(Offset.Zero, Offset.Zero); true })
                        add(CustomAccessibilityAction(if (rightDecision == SwiperDecision.KEEP) keepLabel else deleteLabel) { onSwipeRight(Offset.Zero, Offset.Zero); true })
                        if (swipeDownAction != SwipeDownAction.NONE) {
                            add(CustomAccessibilityAction(swipeDownLabel) { onSwipeDown(Offset.Zero, Offset.Zero); true })
                        }
                    }
                }
                .then(if (fullScreenSwipe) gestureModifier else Modifier)
        ) {
            Box(
                modifier = Modifier
                    .width(cardWidth)
                    .height(cardHeight)
                    .align(Alignment.Center)
                    .onGloballyPositioned {
                        cardGlobalPosition = it.localToWindow(Offset.Zero)
                        onCardSizeChanged(it.size)
                    }
                    .then(if (!fullScreenSwipe) gestureModifier else Modifier)
                    .graphicsLayer {
                        // Offset read in the layer phase: dragging moves
                        // the layer without recomposing the card.
                        val offset = displayOffset()
                        val entranceScale = 0.96f + 0.04f * entrance.value
                        translationX = if (scale > 1f) panOffset.x else offset.x
                        translationY = if (scale > 1f) panOffset.y else offset.y
                        scaleX = scale * entranceScale
                        scaleY = scale * entranceScale
                        alpha = 0.7f + 0.3f * entrance.value
                        rotationZ = if (scale > 1f) {
                            0f
                        } else {
                            SwipeDragMath.rotationDegrees(offset.x, swipeThreshold)
                        }
                        clip = false
                    }
                    // Decision border drawn (not composed) from the
                    // offset: width/alpha track the drag in the draw
                    // phase. Stroke inset by half its width so it sits
                    // inside the card bounds, like Modifier.border.
                    .drawWithContent {
                        drawContent()
                        val decision = dragDecision
                        if (decision != null) {
                            val progress = progressFor(decision, displayOffset())
                            if (progress > 0f) {
                                val widthPx = (1f + 2f * progress).dp.toPx()
                                val inset = widthPx / 2f
                                drawRoundRect(
                                    color = colorFor(decision),
                                    topLeft = Offset(inset, inset),
                                    size = Size(
                                        size.width - widthPx,
                                        size.height - widthPx
                                    ),
                                    cornerRadius = CornerRadius(
                                        (18.dp.toPx() - inset).coerceAtLeast(0f)
                                    ),
                                    alpha = progress,
                                    style = Stroke(width = widthPx)
                                )
                            }
                        }
                    },
            ) {
                Card(modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center), shape = MaterialTheme.shapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    )) {
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Transparent)
                        .clip(MaterialTheme.shapes.medium)) {
                        if (item.isVideo) {
                            VideoPlayer(
                                exoPlayer = exoPlayer,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            val loader = if (item.mimeType == "image/gif") gifImageLoader else imageLoader
                            AsyncImage(
                                model = imageRequest,
                                imageLoader = loader,
                                contentDescription = item.displayName,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.Center
                            )
                        }
                        // Cached gradient brushes, offset read in the draw
                        // phase: feedback tracks the drag without allocating
                        // three radial brushes or recomposing per move. Only
                        // alpha changes while dragging.
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val radius = size.maxDimension * 1.15f
                                    fun feedbackBrush(color: Color, center: Offset) =
                                        Brush.radialGradient(
                                            0.0f to color.copy(alpha = 0.55f),
                                            0.15f to color.copy(alpha = 0.11f),
                                            1.0f to Color.Transparent,
                                            center = center,
                                            radius = radius
                                        )
                                    val leftBrush = feedbackBrush(
                                        leftColor, Offset(0f, size.height)
                                    )
                                    val rightBrush = feedbackBrush(
                                        rightColor, Offset(size.width, size.height)
                                    )
                                    val downBrush = feedbackBrush(
                                        downFeedbackColor,
                                        Offset(size.width / 2f, size.height)
                                    )
                                    onDrawBehind {
                                        val offset = displayOffset()
                                        val horizontal = horizontalProgress(offset)
                                        val down = downProgress(offset)
                                        if (offset.x < 0f && horizontal > 0f) {
                                            drawRect(brush = leftBrush, alpha = horizontal)
                                        }
                                        if (offset.x > 0f && horizontal > 0f) {
                                            drawRect(brush = rightBrush, alpha = horizontal)
                                        }
                                        if (offset.y > 0f && down > 0f) {
                                            drawRect(brush = downBrush, alpha = down)
                                        }
                                    }
                                }
                        )
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (item.isVideo) {
                                val muteDesc = if (isVideoMuted) stringResource(R.string.unmute_video) else stringResource(R.string.mute_video)
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        positioning = TooltipAnchorPosition.Above,
                                        spacingBetweenTooltipAndAnchor = 4.dp
                                    ),
                                    tooltip = { PlainTooltip { Text(muteDesc) } },
                                    state = rememberTooltipState(),
                                    // Align the tooltip anchor itself:
                                    // aligning only the IconButton inside
                                    // it left the control at top-start.
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    IconButton(
                                        onClick = onToggleMute,
                                        modifier = Modifier
                                            .padding(8.dp)
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                    ) {
                                        Icon(
                                            imageVector = if (isVideoMuted) AppIcons.AutoMirrored.Filled.VolumeOff else AppIcons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = muteDesc,
                                            // White on the black scrim in
                                            // every theme: inverseOnSurface
                                            // is dark in dark themes and
                                            // made the icon invisible.
                                            tint = Color.White,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }
                                if (isPendingConversion && !screenshotDeletesVideo) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.5f))
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Filled.Photo,
                                            contentDescription = stringResource(R.string.pending_conversion_desc),
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }

                            val badgeDecision = dragDecision
                            if (badgeDecision != null) {
                                // Badge alpha/scale track the drag in the
                                // layer phase (alpha 0 below the old 0.05
                                // threshold), so the threshold is readable
                                // before release without recomposing.
                                DecisionBadge(
                                    decision = badgeDecision,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 16.dp)
                                        .graphicsLayer {
                                            val progress = progressFor(
                                                badgeDecision, displayOffset()
                                            )
                                            alpha = ((progress - 0.05f) / 0.95f)
                                                .coerceIn(0f, 1f)
                                            val badgeScale = 0.8f + 0.25f * progress
                                            scaleX = badgeScale
                                            scaleY = badgeScale
                                        }
                                        .clearAndSetSemantics { }
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (item.isVideo) {
                                    TextButton(
                                        onClick = {
                                            val nextSpeed = when (videoPlaybackSpeed) {
                                                1.0f -> 1.5f
                                                1.5f -> 2.0f
                                                else -> 1.0f
                                            }
                                            onSetVideoPlaybackSpeed(nextSpeed)
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            containerColor = Color.Black.copy(alpha = 0.55f),
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .align(Alignment.End)
                                            .padding(end = 8.dp)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            "${videoPlaybackSpeed}x",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                // Fixed-height slot: the video speed
                                // button above must not jump when the
                                // pill fades out or reappears.
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(76.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val filenameAlpha by animateFloatAsState(
                                        targetValue = if (
                                            !hideFilename && filenameVisible
                                        ) 1f else 0f,
                                        animationSpec = tween(
                                            FilenamePillTiming
                                                .fadeDurationMs(reduceMotion)
                                        ),
                                        label = "filenamePillAlpha"
                                    )
                                    // No pointer input and no semantics
                                    // of its own: touch-transparent in
                                    // every state (visible/fading/gone),
                                    // so a swipe starting exactly on
                                    // the pill behaves like any other
                                    // card-start swipe. The filename is
                                    // already the card contentDescription.
                                    Surface(
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp, vertical = 10.dp)
                                            .widthIn(max = 420.dp)
                                            .graphicsLayer { alpha = filenameAlpha }
                                            .clearAndSetSemantics { },
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(
                                                horizontal = 16.dp,
                                                vertical = 7.dp
                                            ),
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun VideoPlayer(
    exoPlayer: ExoPlayer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val textureView = remember { TextureView(context) }
    AndroidView(
        factory = {
            textureView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            textureView
        },
        update = { view ->
            exoPlayer.setVideoTextureView(view)
        },
        onRelease = { view ->
            exoPlayer.clearVideoTextureView(view)
        },
        modifier = modifier
    )
}

@Composable
private fun NoMoreItemsMessage(pendingChanges: List<PendingChange>, onShowSummarySheet: () -> Unit) {
    Column(modifier = Modifier
        .fillMaxSize()
        .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.no_more_items))
        Spacer(modifier = Modifier.height(16.dp))
        if (pendingChanges.isNotEmpty()) {
            Button(onClick = onShowSummarySheet) { Text(stringResource(R.string.review_changes)) }
        }
    }
}

@Composable
private fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(modifier = Modifier
        .fillMaxSize()
        .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun AlreadyOrganizedDialog(
    onSelectNewFolders: () -> Unit,
    showResetHistoryButton: Boolean,
    onResetHistory: () -> Unit,
    onResetSingleFolderHistory: () -> Unit,
    skippedCount: Int,
    onReviewSkipped: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = AppIcons.Filled.Check,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            stringResource(R.string.all_organized_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        if (skippedCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            val skippedText = pluralStringResource(R.plurals.skipped_session_items_plurals, skippedCount, skippedCount)
            Text(
                text = skippedText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
        if (skippedCount > 0) {
            Button(
                onClick = onReviewSkipped,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Icon(
                    imageVector = AppIcons.AutoMirrored.Filled.Redo,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.review_skipped_items))
            }
        }
        Button(
            onClick = onSelectNewFolders,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Icon(
                imageVector = AppIcons.Filled.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.select_different_folders))
        }
        Button(
            onClick = onResetSingleFolderHistory,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Icon(
                imageVector = AppIcons.Filled.FolderOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.reset_single_folder))
        }
        if (showResetHistoryButton) {
            Button(
                onClick = onResetHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.reset_all_sorted_media))
            }
        }
        OutlinedButton(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Icon(
                imageVector = AppIcons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.close_app))
        }
    }
}

/**
 * End-of-month screen for a month session: what was finished, how much
 * of it was decided, and the three ways onward. Deliberately no folder
 * or reset wording here; that belongs to the folder flow's
 * [AlreadyOrganizedDialog].
 */
@Composable
private fun MonthCompleteScreen(
    month: YearMonth?,
    isUnknownDate: Boolean,
    totalCount: Int,
    decidedCount: Int,
    skippedCount: Int,
    filter: MediaTypeFilter,
    onBackToMonths: () -> Unit,
    onValidateMissing: suspend () -> Int,
    onRedoMonth: () -> Unit,
    onReviewSkipped: () -> Unit
) {
    val monthLabel = if (isUnknownDate) {
        stringResource(R.string.month_unknown_date_title)
    } else {
        rememberMonthYearLabel(month)
    }
    // Sorting is complete with no pending left, so any item neither
    // decided nor skipped was dropped as missing at apply/refresh
    // validation (ghost MediaStore row). Validate once via the
    // ViewModel (RR2: only that unexplained gap may be marked
    // missing — never items applied away in this session — and
    // items that exist again are un-marked), so home and redo
    // exclude true ghosts and the effective total is reported
    // instead of a "completed" month stuck below its denominator.
    // The validated count is the real gap count, not clamped to the
    // gap, so a gap from another cause is not masked. With a gap,
    // back/redo stay disabled until validation lands, so neither
    // can leave before the ghosts are registered or resurrect them.
    val missingGap = (totalCount - decidedCount - skippedCount).coerceAtLeast(0)
    var missingValidated by remember(month, isUnknownDate, totalCount) {
        mutableIntStateOf(0)
    }
    var missingCheckDone by remember(month, isUnknownDate, totalCount) {
        mutableStateOf(missingGap == 0)
    }
    LaunchedEffect(month, isUnknownDate, totalCount, missingGap) {
        // Runs even with no gap: items that exist again (remounted
        // card) are un-marked here too, not only at the next rescan.
        missingValidated = onValidateMissing()
        missingCheckDone = true
    }
    val effectiveTotal = (totalCount - missingValidated).coerceAtLeast(0)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = AppIcons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            // Filtered scope is declared in the title itself: finishing
            // the images must not claim the whole month is done.
            text = if (isUnknownDate) {
                stringResource(
                    when (filter) {
                        MediaTypeFilter.ALL -> R.string.month_unknown_complete_title
                        MediaTypeFilter.IMAGES ->
                            R.string.month_unknown_complete_title_images
                        MediaTypeFilter.VIDEOS ->
                            R.string.month_unknown_complete_title_videos
                    }
                )
            } else {
                stringResource(
                    when (filter) {
                        MediaTypeFilter.ALL -> R.string.month_complete_title
                        MediaTypeFilter.IMAGES -> R.string.month_complete_title_images
                        MediaTypeFilter.VIDEOS -> R.string.month_complete_title_videos
                    },
                    monthLabel
                )
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.month_complete_summary,
                decidedCount.coerceIn(0, effectiveTotal),
                effectiveTotal
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (skippedCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = pluralStringResource(
                    R.plurals.skipped_session_items_plurals,
                    skippedCount,
                    skippedCount
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (missingValidated > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = pluralStringResource(
                    R.plurals.month_complete_missing_items,
                    missingValidated,
                    missingValidated
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onBackToMonths,
            enabled = missingCheckDone,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(vertical = 4.dp)
        ) {
            Icon(
                imageVector = AppIcons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.month_back_to_months))
        }
        if (skippedCount > 0) {
            OutlinedButton(
                onClick = onReviewSkipped,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(vertical = 4.dp)
            ) {
                Icon(
                    imageVector = AppIcons.AutoMirrored.Filled.Redo,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.month_review_skipped))
            }
        }
        OutlinedButton(
            onClick = onRedoMonth,
            // Until missing validation lands, redo could resurrect
            // ghost items into the restarted session.
            enabled = missingCheckDone,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(vertical = 4.dp)
        ) {
            Icon(
                imageVector = AppIcons.Filled.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                stringResource(
                    when {
                        isUnknownDate && filter == MediaTypeFilter.IMAGES ->
                            R.string.month_unknown_redo_images
                        isUnknownDate && filter == MediaTypeFilter.VIDEOS ->
                            R.string.month_unknown_redo_videos
                        isUnknownDate -> R.string.month_unknown_redo
                        filter == MediaTypeFilter.ALL -> R.string.month_redo
                        filter == MediaTypeFilter.IMAGES -> R.string.month_redo_images
                        else -> R.string.month_redo_videos
                    }
                )
            )
        }
    }
}
