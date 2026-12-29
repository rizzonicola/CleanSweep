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

import com.cleansweep.ui.icons.AppIcons

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import com.cleansweep.R
import com.cleansweep.domain.model.FolderDetails
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.SessionMode
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.AppMenuDivider
import com.cleansweep.ui.components.FastScrollbar
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.components.RenameFolderDialog
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import kotlinx.coroutines.launch
import java.io.File
import java.text.DecimalFormat
import kotlin.math.log10
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SessionSetupScreen(
    windowSizeClass: WindowSizeClass,
    onStartSession: (List<String>) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToDuplicates: () -> Unit,
    onNavigateToTrash: () -> Unit = {},
    onNavigateToStorage: () -> Unit = {},
    viewModel: SessionSetupViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val folderSearchState by viewModel.folderSearchManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchAutofocusEnabled by viewModel.searchAutofocusEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val isExpandedScreen = windowSizeClass.widthSizeClass > WindowWidthSizeClass.Compact
    val pullToRefreshState = rememberPullToRefreshState()
    val logTag ="SessionSetupScreen"

    BackHandler(enabled = uiState.isContextualSelectionMode) {
        viewModel.exitContextualSelectionMode()
    }

    BackHandler(
        enabled = uiState.sessionMode == SessionMode.FOLDER &&
            uiState.searchQuery.isNotEmpty() && !uiState.isContextualSelectionMode
    ) {
        viewModel.updateSearchQuery("")
    }

    // Back clears an active month search instead of leaving the screen,
    // mirroring the folder search above.
    BackHandler(
        enabled = uiState.sessionMode == SessionMode.MONTH &&
            uiState.monthSearchQuery.isNotEmpty() && !uiState.isContextualSelectionMode
    ) {
        viewModel.updateMonthSearchQuery("")
    }

    // Home visibility drives regroup gating in the ViewModel: while
    // the swiper/settings cover home, progress changes only mark the
    // month list dirty and regroup once on return.
    DisposableEffect(viewModel) {
        viewModel.onHomeVisible()
        onDispose { viewModel.onHomeHidden() }
    }

    // Month search in the app locale (not the system one), memoised so
    // filtering/formatter allocation do not run on every recomposition.
    // Accent-insensitive: "decembre" matches "décembre".
    val appLocale = rememberAppLocale()
    val monthFormatter = remember(appLocale) { monthYearFormatter(appLocale) }
    val unknownDateLabel = stringResource(R.string.month_unknown_date_title)
    val visibleMonthSessions = remember(
        uiState.monthSessions, uiState.monthSearchQuery, appLocale,
        monthFormatter, unknownDateLabel
    ) {
        val query = normalizeForMonthSearch(uiState.monthSearchQuery.trim())
        if (query.isEmpty()) {
            uiState.monthSessions
        } else {
            uiState.monthSessions.filter { session ->
                monthSessionMatchesSearch(
                    session, query, monthFormatter, unknownDateLabel
                )
            }
        }
    }

    // Handle toast messages
    LaunchedEffect(uiState.autoResumeBucketIds) {
        val bucketIds = uiState.autoResumeBucketIds
        if (!bucketIds.isNullOrEmpty()) {
            viewModel.consumeAutoResumeNavigation()
            onStartSession(bucketIds)
        }
    }
    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }

    // Pending-persist failure (RR3): toast on return to home while a
    // month's write is still failed (e.g. its exit flush timed out
    // after navigation); it clears only when that month writes OK.
    val monthPersistFailedMessage = stringResource(R.string.month_pending_persist_failed)
    LaunchedEffect(uiState.monthPersistFailed) {
        if (uiState.monthPersistFailed) {
            Toast.makeText(context, monthPersistFailedMessage, Toast.LENGTH_LONG).show()
        }
    }

    // Handle rename dialog
    uiState.showRenameDialogForPath?.let { path ->
        val folder = uiState.allFolderDetails.find { it.path == path }
        if (folder != null) {
            RenameFolderDialog(
                currentFolderName = folder.name,
                onConfirm = { newName ->
                    viewModel.renameFolder(path, newName)
                },
                onDismiss = { viewModel.dismissRenameDialog() }
            )
        }
    }

    // Handle "AddTargetFolder" dialog
    if (uiState.showMoveFolderDialogForPath != null) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.move_to_ellipsis),
            searchLabel = stringResource(R.string.search_destination_label),
            confirmButtonText = stringResource(R.string.move_action),
            autoConfirmOnSelection = false, // Require explicit confirmation
            onDismiss = viewModel::dismissMoveFolderDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = { path -> scope.launch { viewModel.folderSearchManager.selectPath(path) } },
            onConfirm = viewModel::confirmMoveFolderSelection,
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    // Handle "Mark Permanently as Sorted" confirmation dialog
    if (uiState.showMarkAsSortedConfirmation) {
        val foldersToMark = uiState.foldersToMarkAsSorted
        if (foldersToMark.isNotEmpty()) {
            val titleText: String
            val bodyText: String

            if (foldersToMark.size == 1) {
                val singleFolder = foldersToMark.first()
                val isRecursive = singleFolder.path in uiState.recursivelySelectedRoots
                titleText = stringResource(R.string.mark_sorted_title_single)
                bodyText = if (isRecursive) {
                    stringResource(R.string.mark_sorted_body_recursive, singleFolder.name)
                } else {
                    stringResource(R.string.mark_sorted_body_single, singleFolder.name)
                }
            } else {
                titleText = pluralStringResource(R.plurals.mark_sorted_title_multiple, foldersToMark.size, foldersToMark.size)
                bodyText = pluralStringResource(R.plurals.mark_sorted_body_multiple, foldersToMark.size, foldersToMark.size)
            }

            AppDialog(
                onDismissRequest = viewModel::dismissMarkAsSortedDialog,
                title = { Text(text = titleText, style = MaterialTheme.typography.headlineSmall) },
                text = { Text(text = bodyText, style = MaterialTheme.typography.bodyMedium) },
                buttons = {
                    TextButton(onClick = viewModel::dismissMarkAsSortedDialog) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(onClick = viewModel::confirmMarkFolderAsSorted) {
                        Text(stringResource(R.string.confirm))
                    }
                }
            )
        }
    }

    LaunchedEffect(searchAutofocusEnabled) {
        if (searchAutofocusEnabled) {
            focusRequester.requestFocus()
        }
    }

    Scaffold(
        modifier = Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = {
                focusManager.clearFocus()
            })
        },
        topBar = {
            if (uiState.isContextualSelectionMode) {
                ContextualTopAppBar(
                    selectionCount = uiState.contextSelectedFolderPaths.size,
                    canFavorite = uiState.canFavoriteContextualSelection,
                    onClose = viewModel::exitContextualSelectionMode,
                    onSelectAll = viewModel::contextualSelectAll,
                    onMarkAsSorted = viewModel::markSelectedFoldersAsSorted,
                    onToggleFavorite = viewModel::toggleFavoriteForSelectedFolders
                )
            } else {
                DefaultTopAppBar(
                    uiState = uiState,
                    onNavigateToDuplicates = onNavigateToDuplicates,
                    onSortOptionChange = viewModel::changeSortOption,
                    onNavigateToSettings = onNavigateToSettings,
                    onNavigateToTrash = onNavigateToTrash,
                    onNavigateToStorage = onNavigateToStorage
                )
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !uiState.isContextualSelectionMode && uiState.sessionMode == SessionMode.FOLDER,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                // Determine selection state based on visible folders (search results)
                val visibleFolders = uiState.folderCategories.flatMap { it.folders }
                val areAllVisibleSelected = visibleFolders.isNotEmpty() && visibleFolders.all { it.path in uiState.selectedBuckets }

                // If the list is empty (no results), we disable select all or show unselect if things are selected
                val isSelectAllMode = !areAllVisibleSelected

                if (isExpandedScreen) {
                    // For larger screens, stack the FABs vertically at the end.
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { if (isSelectAllMode) viewModel.selectAll() else viewModel.unselectAll() },
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ) {
                            Icon(
                                imageVector = if (isSelectAllMode) AppIcons.Filled.CheckBoxOutlineBlank else AppIcons.Filled.CheckBox,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isSelectAllMode) stringResource(R.string.select_all) else stringResource(R.string.unselect_all))
                        }
                        ExtendedFloatingActionButton(
                            onClick = {
                                if (uiState.selectedBuckets.isNotEmpty()) {
                                    Log.d(
                                        logTag,
                                        "Starting session with ${uiState.selectedBuckets.size} folders: ${uiState.selectedBuckets}"
                                    )
                                    viewModel.saveSelectedBucketsPreference()
                                    onStartSession(viewModel.startFolderSession(uiState.selectedBuckets))
                                }
                            },
                            containerColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Icon(AppIcons.Filled.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.start_session))
                        }
                    }
                } else {
                    // For compact screens, use the centered, two-button layout.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { if (isSelectAllMode) viewModel.selectAll() else viewModel.unselectAll() },
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.align(Alignment.CenterStart)
                        ) {
                            Icon(
                                imageVector = if (isSelectAllMode) AppIcons.Filled.CheckBoxOutlineBlank else AppIcons.Filled.CheckBox,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isSelectAllMode) stringResource(R.string.select_all) else stringResource(R.string.unselect_all))
                        }
                        ExtendedFloatingActionButton(
                            onClick = {
                                if (uiState.selectedBuckets.isNotEmpty()) {
                                    Log.d(
                                        logTag,
                                        "Starting session with ${uiState.selectedBuckets.size} folders: ${uiState.selectedBuckets}"
                                    )
                                    viewModel.saveSelectedBucketsPreference()
                                    onStartSession(viewModel.startFolderSession(uiState.selectedBuckets))
                                }
                            },
                            containerColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            Icon(AppIcons.Filled.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.start_session))
                        }
                    }
                }
            }
        },
        floatingActionButtonPosition = if (isExpandedScreen) FabPosition.End else FabPosition.Center
    ) { paddingValues ->
        Column(modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)) {
            val isMonthMode = uiState.sessionMode == SessionMode.MONTH
            // Hierarchy: mode switch first (it decides what is listed),
            // then search within that mode, then the quieter month
            // filter/sort controls.
            SelectModeChips(
                mode = uiState.sessionMode,
                onModeChange = viewModel::setSessionMode
            )
            HomeSearchPill(
                query = if (isMonthMode) uiState.monthSearchQuery else uiState.searchQuery,
                hintRes = if (isMonthMode) R.string.month_search_hint else R.string.folder_search_hint,
                onQueryChange = {
                    if (isMonthMode) viewModel.updateMonthSearchQuery(it)
                    else viewModel.updateSearchQuery(it)
                },
                onClear = {
                    if (isMonthMode) viewModel.updateMonthSearchQuery("")
                    else viewModel.updateSearchQuery("")
                },
                focusRequester = focusRequester,
                onSearchAction = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                }
            )
            if (isMonthMode) {
                MonthSecondaryControls(
                    filter = uiState.mediaTypeFilter,
                    onFilterChange = viewModel::setMediaTypeFilter,
                    sort = uiState.monthSort,
                    onSortChange = viewModel::setMonthSort
                )
            }
            if (isMonthMode) {
                MonthBucketList(
                    months = visibleMonthSessions,
                    isLoading = uiState.isLoadingMonths,
                    onMonthSelected = { session ->
                        val bucketIds = viewModel.startMonthSession(session)
                        if (bucketIds.isNotEmpty()) onStartSession(bucketIds)
                    },
                    filter = uiState.mediaTypeFilter,
                    searchQuery = uiState.monthSearchQuery,
                    hasMonthMedia = uiState.hasMonthMedia,
                    onClearSearch = { viewModel.updateMonthSearchQuery("") },
                    onClearFilter = {
                        viewModel.setMediaTypeFilter(
                            MediaTypeFilter.ALL
                        )
                    }
                )
            } else PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = viewModel::refreshFolders,
                state = pullToRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .then(
                                if (LocalAppTheme.current == AppTheme.AMOLED) {
                                    Modifier.padding(top = 16.dp)
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            ) {
                when {
                    // Case 1: Initial load, show the scanning message (true first launch/app's data deletion).
                    uiState.isInitialLoad && uiState.showScanningMessage -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(R.string.scanning_device_message),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Case 2: Initial load from cache. Show nothing.
                    uiState.isInitialLoad -> {
                        // Render a just the skeleton while the cache loads.
                    }

                    // Case 3: Load complete, but device has no media folders at all.
                    uiState.allFolderDetails.isEmpty() -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                EmptyStateMessage(modifier = Modifier.fillParentMaxSize())
                            }
                        }
                    }

                    // Case 4: Load complete, but the current search query filters them all out.
                    // Only show this if a search is not actively in progress.
                    uiState.folderCategories.isEmpty() && !uiState.isSearching -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                NoSearchResultsMessage(
                                    searchQuery = uiState.searchQuery,
                                    modifier = Modifier.fillParentMaxSize()
                                )
                            }
                        }
                    }

                    // Case 5: Load complete, display the folder list (or the old list while a new search is debouncing).
                    else -> {
                        val listState = rememberLazyListState()
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                uiState.folderCategories.forEach { category ->
                                    if (category.folders.isNotEmpty()) {
                                        item {
                                            Text(
                                                text = category.name,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                                            )
                                        }
                                        items(category.folders, key = { it.path }) { folder ->
                                            val isSelectedForSession = folder.path in uiState.selectedBuckets
                                            val isSelectedForContext = folder.path in uiState.contextSelectedFolderPaths
                                            EnhancedFolderItem(
                                                folder = folder,
                                                isSelected = if (uiState.isContextualSelectionMode) isSelectedForContext else isSelectedForSession,
                                                isContextualMode = uiState.isContextualSelectionMode,
                                                isFavorite = folder.path in uiState.favoriteFolders,
                                                isRecursiveRoot = folder.path in uiState.recursivelySelectedRoots,
                                                onToggle = {
                                                    if (uiState.isContextualSelectionMode) {
                                                        viewModel.toggleContextualSelection(folder.path)
                                                    } else {
                                                        if (isSelectedForSession) {
                                                            viewModel.unselectBucket(folder.path)
                                                        } else {
                                                            viewModel.selectBucket(folder.path)
                                                        }
                                                    }
                                                },
                                                onLongPress = {
                                                    viewModel.enterContextualSelectionMode(folder.path)
                                                },
                                                onToggleFavorite = { viewModel.toggleFavorite(folder.path) },
                                                onSelectRecursively = { viewModel.selectFolderRecursively(folder.path) },
                                                onDeselectRecursively = { viewModel.deselectChildren(folder.path) },
                                                onRename = { viewModel.showRenameDialog(folder.path) },
                                                onMove = { viewModel.showMoveFolderDialog(folder.path) },
                                                onMarkAsSorted = { viewModel.markFolderAsSorted(folder) }
                                            )
                                        }
                                    }
                                }
                            }
                            FastScrollbar(
                                state = listState,
                                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateMessage(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(bottom = 64.dp) // Offset from FABs
        ) {
            Icon(
                imageVector = AppIcons.Filled.PhotoLibrary,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
            Text(
                text = stringResource(R.string.no_media_folders_found),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.no_media_folders_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun NoSearchResultsMessage(searchQuery: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(bottom = 64.dp) // Offset from FABs
        ) {
            Icon(
                imageVector = AppIcons.Filled.SearchOff,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
            Text(
                text = stringResource(R.string.no_results_found),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.no_search_results_desc, searchQuery),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}


/**
 * Pill search field shared by both home modes. The hint names the mode
 * being searched; focus is visible through the primary border and icon,
 * not colour alone (the border also thickens via the outlined field).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeSearchPill(
    query: String,
    hintRes: Int,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    onSearchAction: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .heightIn(min = 56.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused },
        singleLine = true,
        shape = CircleShape,
        placeholder = {
            Text(
                text = stringResource(hintRes),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        leadingIcon = {
            Icon(
                AppIcons.Filled.Search,
                contentDescription = stringResource(hintRes),
                tint = if (isFocused) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = onClear) {
                    Icon(
                        AppIcons.Filled.Clear,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}

/**
 * Slim top bar: the mode title is the only primary element. Settings stays
 * visible (frequent); duplicates/storage/trash and the folder sort are
 * secondary and live in the overflow menu with text labels instead of
 * competing as five unlabelled icons. Folder sort only applies in folder
 * mode (month order has its own secondary control), so it is only offered
 * there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DefaultTopAppBar(
    uiState: SessionSetupUiState,
    onNavigateToDuplicates: () -> Unit,
    onSortOptionChange: (FolderSortOption) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTrash: () -> Unit = {},
    onNavigateToStorage: () -> Unit = {}
) {
    val isMonthMode = uiState.sessionMode == SessionMode.MONTH
    TopAppBar(
        title = {
            Text(
                text = stringResource(
                    if (isMonthMode) R.string.home_title_months else R.string.home_title_folders
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        actions = {
            var showOverflowMenu by remember { mutableStateOf(false) }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.settings)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onNavigateToSettings) {
                    Icon(
                        AppIcons.Filled.Settings,
                        contentDescription = stringResource(R.string.settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Box {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.more_options)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(
                            AppIcons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.more_options),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.find_duplicates)) },
                        onClick = {
                            showOverflowMenu = false
                            onNavigateToDuplicates()
                        },
                        leadingIcon = { Icon(AppIcons.Filled.ControlPointDuplicate, null) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.bonifica_storage_title)) },
                        onClick = {
                            showOverflowMenu = false
                            onNavigateToStorage()
                        },
                        leadingIcon = { Icon(AppIcons.Filled.Storage, null) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.bonifica_trash_title)) },
                        onClick = {
                            showOverflowMenu = false
                            onNavigateToTrash()
                        },
                        leadingIcon = { Icon(AppIcons.Filled.DeleteOutline, null) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    if (!isMonthMode) {
                        HorizontalDivider()
                        val sortOptions = listOf(
                            FolderSortOption.ALPHABETICAL_ASC to R.string.sort_name_az,
                            FolderSortOption.ALPHABETICAL_DESC to R.string.sort_name_za,
                            FolderSortOption.SIZE_DESC to R.string.sort_size_largest,
                            FolderSortOption.SIZE_ASC to R.string.sort_size_smallest,
                            FolderSortOption.ITEM_COUNT_DESC to R.string.sort_count_most,
                            FolderSortOption.ITEM_COUNT_ASC to R.string.sort_count_fewest
                        )
                        sortOptions.forEach { (option, labelRes) ->
                            val isCurrent = uiState.currentSortOption == option
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(labelRes),
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    onSortOptionChange(option)
                                    showOverflowMenu = false
                                },
                                leadingIcon = {
                                    if (isCurrent) {
                                        Icon(AppIcons.Filled.Check, null)
                                    } else {
                                        Icon(AppIcons.AutoMirrored.Filled.Sort, null)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextualTopAppBar(
    selectionCount: Int,
    canFavorite: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onMarkAsSorted: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.context_selected_count, selectionCount, selectionCount)) },
        navigationIcon = {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.close_selection_mode)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onClose) {
                    Icon(AppIcons.Filled.Close, contentDescription = stringResource(R.string.close_selection_mode))
                }
            }
        },
        actions = {
            if (canFavorite) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.add_to_favorites)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(AppIcons.Filled.Star, contentDescription = stringResource(R.string.add_to_favorites))
                    }
                }
            }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.mark_as_sorted)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onMarkAsSorted) {
                    Icon(AppIcons.Filled.CheckCircleOutline, contentDescription = stringResource(R.string.mark_as_sorted))
                }
            }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.select_all)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onSelectAll) {
                    Icon(AppIcons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun EnhancedFolderItem(
    folder: FolderDetails,
    isSelected: Boolean,
    isContextualMode: Boolean,
    isFavorite: Boolean,
    isRecursiveRoot: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectRecursively: (String) -> Unit,
    onDeselectRecursively: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onMarkAsSorted: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val cardColors = when {
        isSelected -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        LocalAppTheme.current == AppTheme.AMOLED -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        else -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
    }

    val secondaryTextColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = cardColors,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onToggle,
                onLongClick = { if (!isContextualMode) onLongPress() }
            )
            .border(
                width = when {
                    isSelected -> 1.5.dp
                    LocalAppTheme.current == AppTheme.AMOLED -> 1.dp
                    else -> 0.dp
                },
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                },
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.size(44.dp)
                ) {}
                Icon(
                    imageVector = AppIcons.Filled.Folder,
                    contentDescription = stringResource(R.string.cd_folder),
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                if (folder.isPrimarySystemFolder) {
                    Text(
                        text = "S",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = (-7).dp, y = (-7).dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = pluralStringResource(R.plurals.folder_item_desc, folder.itemCount, folder.itemCount, formatFileSize(folder.totalSize)),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor
                )
            }
            if (isFavorite) {
                Icon(imageVector = AppIcons.Filled.Star, contentDescription = stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 2.dp).size(18.dp))
            }
            if (isRecursiveRoot) {
                Icon(imageVector = AppIcons.Filled.AccountTree, contentDescription = stringResource(R.string.includes_subfolders), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f), modifier = Modifier.padding(horizontal = 2.dp).size(18.dp))
            }

            if (!isContextualMode) {
                Box {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.more_options)) } },
                        state = rememberTooltipState()
                    ) {
                        IconButton(onClick = { showContextMenu = true }) {
                            Icon(AppIcons.Filled.MoreVert, stringResource(R.string.more_options))
                        }
                    }
                    AppDropdownMenu(
                        expanded = showContextMenu,
                        onDismissRequest = { showContextMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = {
                                onRename()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(AppIcons.Filled.Edit, null) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.move_to_ellipsis)) },
                            onClick = {
                                onMove()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(AppIcons.AutoMirrored.Filled.DriveFileMove, null) }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(if (isRecursiveRoot) stringResource(R.string.deselect_subfolders) else stringResource(R.string.select_folder_and_subfolders))
                            },
                            onClick = {
                                if (isRecursiveRoot) {
                                    onDeselectRecursively()
                                } else {
                                    onSelectRecursively(folder.path)
                                }
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(AppIcons.Filled.AccountTree, null) }
                        )
                        if (!folder.isSystemFolder) {
                            DropdownMenuItem(
                                text = { Text(if (isFavorite) stringResource(R.string.remove_from_favorites) else stringResource(R.string.add_to_favorites)) },
                                onClick = {
                                    onToggleFavorite(folder.path)
                                    showContextMenu = false
                                },
                                leadingIcon = {
                                    val icon = if (isFavorite) AppIcons.Filled.StarOutline else AppIcons.Filled.Star
                                    Icon(icon, null)
                                }
                            )
                        }
                        AppMenuDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mark_permanently_as_sorted), color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                onMarkAsSorted()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(AppIcons.Filled.CheckCircleOutline, null, tint = MaterialTheme.colorScheme.error) }
                        )
                    }
                }
            }

            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggle() }
            )
        }
    }
}

private fun formatPathForDisplay(path: String): Pair<String, String> {
    val file = File(path)
    val name = file.name
    val parentPath = file.parent?.replace("/storage/emulated/0", "") ?: ""
    val displayParent = if (parentPath.length > 30) "...${parentPath.takeLast(27)}" else parentPath
    return Pair(name, displayParent)
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(size.toDouble()) / log10(1024.0)).toInt()
    val formatter = DecimalFormat("#,##0.#")
    return formatter.format(size / 1024.0.pow(digitGroups.toDouble())) + " " + units[digitGroups]
}
