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

package com.cleansweep.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.R
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.AppLocale
import com.cleansweep.data.repository.DuplicateScanScope
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.FolderSelectionMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.SimilarityThresholdLevel
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.data.repository.UnselectScanScope
import com.cleansweep.domain.bus.AppLifecycleEventBus
import com.cleansweep.domain.session.MonthPendingPersist
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.repository.DuplicatesRepository
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.usecase.SimilarFinderUseCase
import com.cleansweep.util.HiddenFileFilter
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.theme.AppColorTheme
import com.cleansweep.ui.theme.AppTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

data class DetailedIndexingStatus(
    val indexed: Int,
    val total: Int,
    val unindexedUserFiles: Int,
    val unindexedHiddenFiles: Int
)

data class SettingsUiState(
    val toastMessage: String? = null,
    val showDefaultPathSearchDialog: Boolean = false,
    val showForgetMediaSearchDialog: Boolean = false,
    val showAccentColorDialog: Boolean = false,
    val showResetDialogsConfirmation: Boolean = false,
    val showResetHistoryConfirmation: Boolean = false,
    val showResetSourceFavoritesConfirmation: Boolean = false,
    val showResetTargetFavoritesConfirmation: Boolean = false,
    val missingImportedFolders: List<String>? = null,
    val showConfirmForgetFolderDialog: Boolean = false,
    val folderToForget: String? = null,
    val indexingStatus: DetailedIndexingStatus? = null,
    val isIndexingStatusLoading: Boolean = false, // To show spinner for quick refresh
    val isIndexing: Boolean = false, // For the long-running full scan
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val showDuplicateScanScopeDialog: Boolean = false,
    val showDuplicateScanScopeFolderSearch: Boolean = false,
    val isSearchingForIncludeList: Boolean = true,
    val unindexedFilePaths: List<String> = emptyList(),
    val showUnindexedFilesDialog: Boolean = false,
    val showHiddenUnindexedFiles: Boolean = false
)

private const val MAX_IMPORT_CHARS = 1_000_000
private const val MAX_IMPORT_ENTRIES = 10_000

@OptIn(FlowPreview::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val duplicatesRepository: DuplicatesRepository,
    private val similarFinderUseCase: SimilarFinderUseCase,
    private val appLifecycleEventBus: AppLifecycleEventBus,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    val folderSearchManager: FolderSearchManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    // Anti double-tap for the global history reset (R14).
    private val resetHistoryInProgress = AtomicBoolean(false)

    // Color-theme selection and the manual dynamic-colors toggle write
    // the same preference (selecting a theme also forces dynamic
    // on/off): both go through this mutex in call order, so a theme
    // write still in flight can no longer land after — and overwrite —
    // a manual toggle made right after it (R10). lastRequestedColorTheme
    // closes the re-tap guard in the window before the StateFlow
    // catches up with the write.
    private val themeWriteMutex = Mutex()
    private val lastRequestedColorTheme = AtomicReference<AppColorTheme?>(null)

    val debouncedSearchQuery: StateFlow<String> = _uiState
        .map { it.searchQuery }
        .debounce(200L)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val displayedUnindexedFiles: StateFlow<List<String>> = uiState.map { state ->
        if (state.showHiddenUnindexedFiles) {
            state.unindexedFilePaths
        } else {
            state.unindexedFilePaths.filterNot { HiddenFileFilter.isUiHidden(it) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentTheme: StateFlow<AppTheme> = preferencesRepository.themeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppTheme.SYSTEM
        )

    val colorTheme: StateFlow<AppColorTheme> = preferencesRepository.colorThemeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppColorTheme.CLASSIC
        )

    val currentLocale: StateFlow<AppLocale> = preferencesRepository.appLocaleFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppLocale.SYSTEM
        )

    val useDynamicColors: StateFlow<Boolean> = preferencesRepository.useDynamicColorsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = true
        )

    val accentColorKey: StateFlow<String> = preferencesRepository.accentColorKeyFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = PreferencesRepository.DEFAULT_ACCENT_COLOR_KEY
        )

    val compactFolderView: StateFlow<Boolean> = preferencesRepository.compactFolderViewFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val hideFilename: StateFlow<Boolean> = preferencesRepository.hideFilenameFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val invertSwipe: StateFlow<Boolean> = preferencesRepository.invertSwipeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    val fullScreenSwipe: StateFlow<Boolean> = preferencesRepository.fullScreenSwipeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            // Matches the preference default (swipe may start beside
            // the card) so the switch does not flip on load.
            initialValue = true
        )

    val folderSelectionMode: StateFlow<FolderSelectionMode> =
        preferencesRepository.folderSelectionModeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = FolderSelectionMode.REMEMBER
            )

    val rememberProcessedMedia: StateFlow<Boolean> =
        preferencesRepository.rememberProcessedMediaFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = true
            )

    val unfavoriteRemovesFromBar: StateFlow<Boolean> =
        preferencesRepository.unfavoriteRemovesFromBarFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PreferencesRepository.DEFAULT_UNFAVORITE_REMOVES_FROM_BAR
            )

    val hideSkipButton: StateFlow<Boolean> =
        preferencesRepository.hideSkipButtonFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PreferencesRepository.DEFAULT_HIDE_SKIP_BUTTON
            )

    val defaultAlbumCreationPath: StateFlow<String> =
        preferencesRepository.defaultAlbumCreationPathFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, PreferencesRepository.DEFAULT_ALBUM_CREATION_PATH)

    val showFavoritesInSetup: StateFlow<Boolean> =
        preferencesRepository.showFavoritesFirstInSetupFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = true
            )

    val searchAutofocusEnabled: StateFlow<Boolean> =
        preferencesRepository.searchAutofocusEnabledFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false
            )

    val skipPartialExpansion: StateFlow<Boolean> =
        preferencesRepository.skipPartialExpansionFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = true
            )

    val useFullScreenSummarySheet: StateFlow<Boolean> =
        preferencesRepository.useFullScreenSummarySheetFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false
            )

    val folderBarLayout: StateFlow<FolderBarLayout> =
        preferencesRepository.folderBarLayoutFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = FolderBarLayout.HORIZONTAL
            )

    val folderNameLayout: StateFlow<FolderNameLayout> =
        preferencesRepository.folderNameLayoutFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = FolderNameLayout.ABOVE
            )

    val useLegacyFolderIcons: StateFlow<Boolean> =
        preferencesRepository.useLegacyFolderIconsFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false
            )

    val addFolderFocusTarget: StateFlow<AddFolderFocusTarget> =
        preferencesRepository.addFolderFocusTargetFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = AddFolderFocusTarget.SEARCH_PATH
            )

    val swipeSensitivity: StateFlow<SwipeSensitivity> =
        preferencesRepository.swipeSensitivityFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = SwipeSensitivity.MEDIUM
            )

    val swipeDownAction: StateFlow<SwipeDownAction> =
        preferencesRepository.swipeDownActionFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = SwipeDownAction.NONE
            )

    val addFavoriteToTargetByDefault: StateFlow<Boolean> =
        preferencesRepository.addFavoriteToTargetByDefaultFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = true
            )

    val hintOnExistingFolderName: StateFlow<Boolean> =
        preferencesRepository.hintOnExistingFolderNameFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = true
            )

    val defaultVideoSpeed: StateFlow<Float> =
        preferencesRepository.defaultVideoSpeedFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PreferencesRepository.DEFAULT_VIDEO_SPEED
            )

    val screenshotDeletesVideo: StateFlow<Boolean> =
        preferencesRepository.screenshotDeletesVideoFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false
            )

    val screenshotJpegQuality: StateFlow<String> =
        preferencesRepository.screenshotJpegQualityFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PreferencesRepository.DEFAULT_SCREENSHOT_JPEG_QUALITY
            )

    val similarityThresholdLevel: StateFlow<SimilarityThresholdLevel> =
        preferencesRepository.similarityThresholdLevelFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = SimilarityThresholdLevel.BALANCED
            )

    val duplicateScanScope: StateFlow<DuplicateScanScope> =
        preferencesRepository.duplicateScanScopeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = DuplicateScanScope.ALL_FILES
            )

    val duplicateScanIncludeList: StateFlow<Set<String>> =
        preferencesRepository.duplicateScanIncludeListFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = emptySet()
            )

    val duplicateScanExcludeList: StateFlow<Set<String>> =
        preferencesRepository.duplicateScanExcludeListFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = emptySet()
            )

    val unselectAllInSearchScope: StateFlow<UnselectScanScope> =
        preferencesRepository.unselectAllInSearchScopeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = UnselectScanScope.GLOBAL
            )


    val standardAlbumDirectories: List<Pair<String, String>> = listOf(
        "Pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath,
        "DCIM" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath,
        "Movies" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath
    )

    val appVersion: String by lazy {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "N/A"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "N/A"
        }
    }

    init {
        observeAppLifecycle()
    }

    private fun observeAppLifecycle() {
        viewModelScope.launch {
            appLifecycleEventBus.appResumeEvent.collect {
                if (_uiState.value.showDefaultPathSearchDialog || _uiState.value.showForgetMediaSearchDialog) {
                    dismissFolderSearchDialog()
                    showToast(context.getString(R.string.folder_list_refreshed_toast))
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleSearch() {
        _uiState.update {
            val isNowActive = !it.isSearchActive
            it.copy(
                isSearchActive = isNowActive,
                searchQuery = if (!isNowActive) "" else it.searchQuery // Clear query on close
            )
        }
    }

    fun exportTargetFavorites(uri: Uri) {
        viewModelScope.launch {
            try {
                val favorites = preferencesRepository.targetFavoriteFoldersFlow.first()
                if (favorites.isEmpty()) {
                    showToast(context.getString(R.string.no_target_favs_export))
                    return@launch
                }

                val existenceMap = mediaRepository.getFolderExistence(favorites)
                val existingFavorites = favorites.filter { existenceMap[it] == true }
                val skippedCount = favorites.size - existingFavorites.size

                if (existingFavorites.isEmpty()) {
                    showToast(context.getString(R.string.no_existing_favs_export))
                    return@launch
                }

                val jsonArray = JSONArray(existingFavorites)
                val jsonString = jsonArray.toString(2)

                context.contentResolver.openFileDescriptor(uri, "w")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { fileOutputStream ->
                        fileOutputStream.write(jsonString.toByteArray())
                    }
                }

                val baseMessage = context.resources.getQuantityString(
                    R.plurals.exported_favs_toast,
                    existingFavorites.size,
                    existingFavorites.size
                )
                val toastMessage = if (skippedCount > 0) {
                    baseMessage + context.resources.getQuantityString(
                        R.plurals.exported_favs_skipped_suffix,
                        skippedCount,
                        skippedCount
                    )
                } else {
                    baseMessage
                }
                showToast(toastMessage)

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(context.getString(R.string.error_prefix, e.message))
            }
        }
    }

    fun importTargetFavorites(uri: Uri) {
        viewModelScope.launch {
            try {
                // Bounded read: never materialise an unbounded file before
                // the size cap (a huge import OOMed before the check).
                val jsonString = context.contentResolver.openInputStream(uri)?.use { stream ->
                    val reader = BufferedReader(InputStreamReader(stream))
                    val buffer = CharArray(8192)
                    val builder = StringBuilder()
                    while (true) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        if (builder.length + read > MAX_IMPORT_CHARS) {
                            throw Exception("Import file too large.")
                        }
                        builder.append(buffer, 0, read)
                    }
                    builder.toString()
                } ?: throw Exception("Could not read file.")
                val jsonArray = JSONArray(jsonString)
                val entriesTruncated = jsonArray.length() > MAX_IMPORT_ENTRIES
                val importedPaths = (0 until minOf(jsonArray.length(), MAX_IMPORT_ENTRIES))
                    .mapNotNull { jsonArray.optString(it)?.trim() }
                    .filter { it.isNotBlank() && it.startsWith("/") && ".." !in it.split("/") }
                    .toSet()

                if (importedPaths.isEmpty()) {
                    showToast(context.getString(R.string.import_no_paths_found))
                    return@launch
                }

                val existenceMap = mediaRepository.getFolderExistence(importedPaths)
                val existingPaths = importedPaths.filter { existenceMap[it] == true }.toSet()
                val missingPaths = importedPaths.filter { existenceMap[it] == false }

                if (existingPaths.isNotEmpty()) {
                    preferencesRepository.addTargetFavoriteFolders(existingPaths)
                }

                val truncationNote = if (entriesTruncated) {
                    " " + context.getString(R.string.import_entries_truncated, MAX_IMPORT_ENTRIES)
                } else ""
                if (missingPaths.isNotEmpty()) {
                    _uiState.update { it.copy(missingImportedFolders = missingPaths) }
                    showToast(context.resources.getQuantityString(
                        R.plurals.imported_favs_missing,
                        existingPaths.size,
                        existingPaths.size
                    ) + truncationNote)
                } else {
                    showToast(context.resources.getQuantityString(
                        R.plurals.imported_favs_success,
                        existingPaths.size,
                        existingPaths.size
                    ) + truncationNote)
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: JSONException) {
                showToast(context.getString(R.string.import_invalid_format))
            } catch (e: Exception) {
                showToast(context.getString(R.string.error_prefix, e.message))
            }
        }
    }

    fun createAndImportMissingFolders() {
        viewModelScope.launch {
            val missingFolders = _uiState.value.missingImportedFolders ?: return@launch
            val createdFolders = mutableSetOf<String>()

            val storageRoot = Environment.getExternalStorageDirectory().absolutePath
            missingFolders.filter { it.startsWith(storageRoot + "/") }.forEach { path ->
                val parent = File(path).parent
                val name = File(path).name
                if (parent != null && name.isNotBlank()) {
                    mediaRepository.createNewFolder(name, parent).onSuccess {
                        createdFolders.add(it)
                    }
                }
            }

            if (createdFolders.isNotEmpty()) {
                preferencesRepository.addTargetFavoriteFolders(createdFolders)
                showToast(context.resources.getQuantityString(
                    R.plurals.created_missing_folders_toast,
                    createdFolders.size,
                    createdFolders.size
                ))
            } else {
                showToast(context.getString(R.string.could_not_create_folders))
            }
            dismissMissingFoldersDialog()
        }
    }

    fun dismissMissingFoldersDialog() {
        _uiState.update { it.copy(missingImportedFolders = null) }
    }


    fun setTheme(theme: AppTheme) {
        viewModelScope.launch {
            preferencesRepository.setTheme(theme)
        }
    }

    fun setColorTheme(colorTheme: AppColorTheme) {
        // Re-tapping the selected theme must not reset a dynamic-colors
        // choice the user made manually after selecting it. The guard
        // also covers a selection whose write has not landed yet
        // (R10): the StateFlow alone still shows the previous theme.
        if (colorTheme == (lastRequestedColorTheme.get() ?: this.colorTheme.value)) return
        lastRequestedColorTheme.set(colorTheme)
        viewModelScope.launch {
            themeWriteMutex.withLock {
                try {
                    preferencesRepository.setColorTheme(colorTheme)
                } catch (e: CancellationException) {
                    lastRequestedColorTheme.compareAndSet(colorTheme, null)
                    throw e
                } catch (e: Exception) {
                    // Allow re-tapping the same theme to retry a failed write.
                    lastRequestedColorTheme.compareAndSet(colorTheme, null)
                    throw e
                }
            }
        }
    }

    fun setAppLocale(locale: AppLocale) {
        viewModelScope.launch {
            preferencesRepository.setAppLocale(locale)
        }
    }

    fun setUseDynamicColors(enabled: Boolean) {
        // Same mutex as setColorTheme (R10): call order is write order.
        viewModelScope.launch {
            themeWriteMutex.withLock {
                preferencesRepository.setUseDynamicColors(enabled)
            }
        }
    }

    fun setAccentColor(key: String) {
        viewModelScope.launch {
            preferencesRepository.setAccentColorKey(key)
            dismissAccentColorDialog()
        }
    }

    fun showAccentColorDialog() {
        _uiState.update { it.copy(showAccentColorDialog = true) }
    }

    fun dismissAccentColorDialog() {
        _uiState.update { it.copy(showAccentColorDialog = false) }
    }

    fun resetOnboarding() {
        viewModelScope.launch {
            preferencesRepository.resetOnboarding()
            showToast(context.getString(R.string.onboarding_replay_toast))
        }
    }

    fun setCompactFolderView(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCompactFolderView(enabled)
        }
    }

    fun setHideFilename(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideFilename(enabled)
        }
    }

    fun setInvertSwipe(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setInvertSwipe(enabled)
        }
    }

    fun setFullScreenSwipe(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFullScreenSwipe(enabled)
        }
    }

    fun setFolderSelectionMode(mode: FolderSelectionMode) {
        viewModelScope.launch {
            preferencesRepository.setFolderSelectionMode(mode)
        }
    }

    fun setRememberProcessedMedia(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setRememberProcessedMedia(enabled)
        }
    }

    fun setUnfavoriteRemovesFromBar(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUnfavoriteRemovesFromBar(enabled)
        }
    }

    fun setHideSkipButton(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideSkipButton(enabled)
        }
    }

    fun setShowFavoritesInSetup(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowFavoritesFirstInSetup(enabled)
        }
    }

    fun setSearchAutofocusEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSearchAutofocusEnabled(enabled)
        }
    }

    fun onSkipPartialExpansionChanged(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSkipPartialExpansion(enabled)
        }
    }

    fun onUseFullScreenSummarySheetChanged(useFullScreen: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseFullScreenSummarySheet(useFullScreen)
        }
    }

    fun setFolderBarLayout(layout: FolderBarLayout) {
        viewModelScope.launch {
            preferencesRepository.setFolderBarLayout(layout)
        }
    }

    fun setFolderNameLayout(layout: FolderNameLayout) {
        viewModelScope.launch {
            preferencesRepository.setFolderNameLayout(layout)
        }
    }

    fun setUseLegacyFolderIcons(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseLegacyFolderIcons(enabled)
        }
    }

    fun setAddFolderFocusTarget(target: AddFolderFocusTarget) {
        viewModelScope.launch {
            preferencesRepository.setAddFolderFocusTarget(target)
        }
    }

    fun setSwipeSensitivity(sensitivity: SwipeSensitivity) {
        viewModelScope.launch {
            preferencesRepository.setSwipeSensitivity(sensitivity)
        }
    }

    fun setSwipeDownAction(action: SwipeDownAction) {
        viewModelScope.launch {
            preferencesRepository.setSwipeDownAction(action)
        }
    }

    fun setSimilarityThresholdLevel(level: SimilarityThresholdLevel) {
        viewModelScope.launch {
            // Compare with the persisted value, not the StateFlow initial
            // value, which may still be stale before DataStore emits.
            if (level == preferencesRepository.similarityThresholdLevelFlow.first()) return@launch
            performSimilarityThresholdChange(level)
        }
    }

    private fun performSimilarityThresholdChange(level: SimilarityThresholdLevel) {
        viewModelScope.launch {
            // Clearing results is sufficient when the threshold changes.
            duplicatesRepository.clearAllScanResults()
            preferencesRepository.setSimilarityThresholdLevel(level)
        }
    }

    fun setAddFavoriteToTargetByDefault(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAddFavoriteToTargetByDefault(enabled)
        }
    }

    fun setHintOnExistingFolderName(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHintOnExistingFolderName(enabled)
        }
    }

    fun setDefaultVideoSpeed(speed: Float) {
        viewModelScope.launch {
            preferencesRepository.setDefaultVideoSpeed(speed)
        }
    }

    fun setScreenshotDeletesVideo(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setScreenshotDeletesVideo(enabled)
        }
    }

    fun setScreenshotJpegQuality(quality: String) {
        viewModelScope.launch {
            preferencesRepository.setScreenshotJpegQuality(quality)
        }
    }

    fun resetProcessedMediaIds() {
        viewModelScope.launch {
            // Pending-only history counts too (R1): saved month pending
            // (including an unreadable corrupt remainder) must be
            // resettable from here, not only processed marks.
            val hasHistory = preferencesRepository.processedMediaPathsFlow.first().isNotEmpty() ||
                preferencesRepository.hasSavedMonthPendingFlow.first() ||
                preferencesRepository.hasSavedMonthResumeFlow.first()
            if (!hasHistory) {
                showToast(context.getString(R.string.no_history_to_reset))
                return@launch
            }
            // Confirmation is mandatory: no dont-ask-again bypass.
            _uiState.update { it.copy(showResetHistoryConfirmation = true) }
        }
    }

    fun confirmResetDialogWarnings() {
        viewModelScope.launch {
            preferencesRepository.resetDialogConfirmations()
            showToast(context.getString(R.string.all_dialog_warnings_reset))
            _uiState.update { it.copy(showResetDialogsConfirmation = false) }
        }
    }

    fun confirmResetHistory() {
        viewModelScope.launch {
            performResetProcessedMediaIds()
        }
    }

    private fun performResetProcessedMediaIds() {
        if (!resetHistoryInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                // Coordinated with pending persists (R1/S2): invalidate
                // every month's in-flight write, then clear under the
                // shared write lock, so a late flush cannot resurrect
                // the pending decisions this reset just cleared.
                // invalidateAll also bumps the reset epoch (RR1): a
                // swiper alive in the back stack under Settings drops
                // its in-memory pre-reset pending/decided state, so
                // its next decision cannot rewrite them either.
                MonthPendingPersist.invalidateAll()
                MonthPendingPersist.withWriteLock {
                    preferencesRepository.clearProcessedMediaPaths()
                    preferencesRepository.clearPermanentlySortedFolders()
                }
                MonthPendingPersist.markPersistSucceeded()
                folderUpdateEventBus.post(FolderUpdateEvent.FullRefreshRequired)
                showToast(context.getString(R.string.sorted_history_reset_success))
                _uiState.update { it.copy(showResetHistoryConfirmation = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MonthPendingPersist.markPersistFailed()
                showToast(context.getString(R.string.history_reset_failed))
            } finally {
                resetHistoryInProgress.set(false)
            }
        }
    }

    fun forgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showConfirmForgetFolderDialog = true,
                    folderToForget = folderPath
                )
            }
            // Dismiss the search dialog regardless
            dismissFolderSearchDialog()
        }
    }

    fun confirmForgetSortedMediaInFolder() {
        viewModelScope.launch {
            val folderPath = _uiState.value.folderToForget ?: return@launch
            performForgetSortedMediaInFolder(folderPath)
        }
    }

    private fun performForgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            preferencesRepository.removeProcessedMediaPathsInFolder(folderPath)
            preferencesRepository.removePermanentlySortedFolder(folderPath)
            folderUpdateEventBus.post(FolderUpdateEvent.FullRefreshRequired)
            showToast(context.getString(R.string.folder_history_forgotten, File(folderPath).name))
            _uiState.update {
                it.copy(
                    showConfirmForgetFolderDialog = false,
                    folderToForget = null,
                )
            }
        }
    }

    fun clearSourceFavorites() {
        viewModelScope.launch {
            val favorites = preferencesRepository.sourceFavoriteFoldersFlow.first()
            if (favorites.isEmpty()) {
                showToast(context.getString(R.string.no_source_favs_to_reset))
                return@launch
            }

            _uiState.update { it.copy(showResetSourceFavoritesConfirmation = true) }
        }
    }

    fun confirmClearSourceFavorites() {
        viewModelScope.launch {
            performClearSourceFavorites()
        }
    }

    private fun performClearSourceFavorites() {
        viewModelScope.launch {
            preferencesRepository.clearAllSourceFavorites()
            showToast(context.getString(R.string.source_favs_cleared))
            _uiState.update { it.copy(showResetSourceFavoritesConfirmation = false) }
        }
    }

    fun clearTargetFavorites() {
        viewModelScope.launch {
            val favorites = preferencesRepository.targetFavoriteFoldersFlow.first()
            if (favorites.isEmpty()) {
                showToast(context.getString(R.string.no_target_favs_to_reset))
                return@launch
            }

            _uiState.update { it.copy(showResetTargetFavoritesConfirmation = true) }
        }
    }

    fun confirmClearTargetFavorites() {
        viewModelScope.launch {
            performClearTargetFavorites()
        }
    }

    private fun performClearTargetFavorites() {
        viewModelScope.launch {
            preferencesRepository.clearAllTargetFavorites()
            showToast(context.getString(R.string.target_favs_cleared))
            _uiState.update { it.copy(showResetTargetFavoritesConfirmation = false) }
        }
    }

    fun onDefaultAlbumPathChanged(newPath: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultAlbumCreationPath(newPath)
        }
    }

    fun showDefaultPathSearchDialog() {
        viewModelScope.launch {
            folderSearchManager.prepareForSearch(
                initialPath = defaultAlbumCreationPath.value,
                coroutineScope = viewModelScope
            )
            _uiState.update { it.copy(showDefaultPathSearchDialog = true) }
        }
    }

    fun showForgetMediaSearchDialog() {
        viewModelScope.launch {
            val foldersWithHistory = mediaRepository.getFoldersWithProcessedMedia()
            if (foldersWithHistory.isEmpty()) {
                showToast(context.getString(R.string.no_sorted_history_toast))
                return@launch
            }
            folderSearchManager.prepareWithPreFilteredList(foldersWithHistory)
            _uiState.update { it.copy(showForgetMediaSearchDialog = true) }
        }
    }

    fun onPathSelected(path: String) {
        viewModelScope.launch {
            folderSearchManager.selectPath(path)
        }
    }

    fun dismissFolderSearchDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(
            showDefaultPathSearchDialog = false,
            showForgetMediaSearchDialog = false,
            showDuplicateScanScopeFolderSearch = false
        ) }
    }

    fun confirmDefaultPathSelection() {
        val selectedPath = folderSearchManager.state.value.browsePath
        if (selectedPath != null) {
            onDefaultAlbumPathChanged(selectedPath)
        }
        dismissFolderSearchDialog()
    }

    fun resetDialogWarnings() {
        _uiState.update { it.copy(showResetDialogsConfirmation = true) }
    }

    fun dismissDialog(dialog: String) {
        when(dialog) {
            "resetWarnings" -> _uiState.update { it.copy(showResetDialogsConfirmation = false) }
            "resetHistory" -> _uiState.update { it.copy(showResetHistoryConfirmation = false) }
            "resetSource" -> _uiState.update { it.copy(showResetSourceFavoritesConfirmation = false) }
            "resetTarget" -> _uiState.update { it.copy(showResetTargetFavoritesConfirmation = false) }
            "forgetFolder" -> _uiState.update { it.copy(showConfirmForgetFolderDialog = false, folderToForget = null) }
        }
    }


    fun refreshIndexingStatus() {
        if (_uiState.value.isIndexingStatusLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isIndexingStatusLoading = true, indexingStatus = null, unindexedFilePaths = emptyList()) }
            val status = mediaRepository.getIndexingStatus()
            val unindexedPaths = mediaRepository.getUnindexedMediaPaths()
            val unindexedHidden = unindexedPaths.count { path -> HiddenFileFilter.isUiHidden(path) }
            val unindexedUser = unindexedPaths.size - unindexedHidden

            _uiState.update {
                it.copy(
                    isIndexingStatusLoading = false,
                    indexingStatus = DetailedIndexingStatus(
                        indexed = status.indexed,
                        total = status.total,
                        unindexedUserFiles = unindexedUser,
                        unindexedHiddenFiles = unindexedHidden
                    ),
                    unindexedFilePaths = unindexedPaths
                )
            }
        }
    }

    fun triggerFullScan() {
        if (_uiState.value.isIndexing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isIndexing = true) }
            val success = mediaRepository.triggerFullMediaStoreScan()
            if (success) {
                showToast(context.getString(R.string.full_device_scan_complete))
            } else {
                showToast(context.getString(R.string.scan_failed_interrupted))
            }
            refreshIndexingStatus() // Refresh status after scan
            _uiState.update { it.copy(isIndexing = false) }
        }
    }

    fun showUnindexedFilesDialog() {
        if (_uiState.value.unindexedFilePaths.isNotEmpty()) {
            _uiState.update { it.copy(showUnindexedFilesDialog = true) }
        }
    }

    fun dismissUnindexedFilesDialog() {
        _uiState.update { it.copy(showUnindexedFilesDialog = false, showHiddenUnindexedFiles = false) }
    }

    fun toggleShowHiddenUnindexedFiles() {
        _uiState.update { it.copy(showHiddenUnindexedFiles = !it.showHiddenUnindexedFiles) }
    }


    private fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    // --- Duplicate Scan Scope ---
    fun showDuplicateScanScopeDialog() {
        _uiState.update { it.copy(showDuplicateScanScopeDialog = true) }
    }

    fun dismissDuplicateScanScopeDialog() {
        _uiState.update { it.copy(showDuplicateScanScopeDialog = false) }
    }

    fun setDuplicateScanScope(scope: DuplicateScanScope) {
        viewModelScope.launch {
            preferencesRepository.setDuplicateScanScope(scope)
        }
    }

    fun setUnselectAllInSearchScope(scope: UnselectScanScope) {
        viewModelScope.launch {
            preferencesRepository.setUnselectAllInSearchScope(scope)
        }
    }

    fun showDuplicateScanScopeFolderSearch(isForIncludeList: Boolean) {
        viewModelScope.launch {
            val currentList = if (isForIncludeList) {
                preferencesRepository.duplicateScanIncludeListFlow.first()
            } else {
                preferencesRepository.duplicateScanExcludeListFlow.first()
            }
            folderSearchManager.prepareForSearch(
                initialPath = defaultAlbumCreationPath.value.ifBlank { null },
                coroutineScope = viewModelScope,
                excludedFolders = currentList
            )
            _uiState.update { it.copy(
                showDuplicateScanScopeFolderSearch = true,
                isSearchingForIncludeList = isForIncludeList
            ) }
        }
    }

    fun addFolderToScanScopeList(path: String) {
        viewModelScope.launch {
            if (_uiState.value.isSearchingForIncludeList) {
                val newList = preferencesRepository.duplicateScanIncludeListFlow.first()
                    .toMutableSet().apply { add(path) }
                preferencesRepository.setDuplicateScanIncludeList(newList)
            } else {
                val newList = preferencesRepository.duplicateScanExcludeListFlow.first()
                    .toMutableSet().apply { add(path) }
                preferencesRepository.setDuplicateScanExcludeList(newList)
            }
        }
        dismissFolderSearchDialog()
    }

    fun removeFolderFromScanScopeList(path: String) {
        viewModelScope.launch {
            when (preferencesRepository.duplicateScanScopeFlow.first()) {
                DuplicateScanScope.INCLUDE_LIST -> {
                    val newList = preferencesRepository.duplicateScanIncludeListFlow.first()
                        .toMutableSet().apply { remove(path) }
                    preferencesRepository.setDuplicateScanIncludeList(newList)
                }
                DuplicateScanScope.EXCLUDE_LIST -> {
                    val newList = preferencesRepository.duplicateScanExcludeListFlow.first()
                        .toMutableSet().apply { remove(path) }
                    preferencesRepository.setDuplicateScanExcludeList(newList)
                }
                DuplicateScanScope.ALL_FILES -> Unit
            }
        }
    }
}
