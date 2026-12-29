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

package com.cleansweep.data.repository

import android.content.Context
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthPendingCodec
import com.cleansweep.domain.session.MonthResumeCodec
import com.cleansweep.domain.session.MonthResumeState
import com.cleansweep.domain.session.StringSetCodec
import com.cleansweep.ui.theme.AppColorTheme
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.dynamicColorsOnSelect
import com.cleansweep.ui.theme.predefinedAccentColors
import com.cleansweep.ui.theme.resolveAppColorTheme
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class FolderSelectionMode {
    ALL,
    REMEMBER,
    NONE
}

enum class SummaryViewMode {
    LIST,
    GRID,
    COMPACT
}

enum class FolderBarLayout {
    HORIZONTAL,
    VERTICAL
}

enum class AddFolderFocusTarget {
    SEARCH_PATH,
    FOLDER_NAME,
    NONE
}

enum class SwipeSensitivity {
    LOW,
    MEDIUM,
    HIGH
}

enum class FolderNameLayout {
    ABOVE,
    BELOW,
    HIDDEN
}

enum class SimilarityThresholdLevel {
    STRICT,
    BALANCED,
    LOOSE
}

enum class DuplicateScanScope {
    ALL_FILES,
    INCLUDE_LIST,
    EXCLUDE_LIST
}

enum class SwipeDownAction {
    NONE,
    MOVE_TO_EDIT,
    SKIP_ITEM,
    ADD_TARGET_FOLDER,
    SHARE,
    OPEN_WITH
}

enum class UnselectScanScope {
    GLOBAL,
    VISIBLE_ONLY
}

enum class AppLocale(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    ITALIAN("it"),
    FRENCH("fr")
}


@Singleton
class PreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        /**
         * Single source of truth for defaults that are also needed as
         * StateFlow initial values in ViewModels. Divergent copies caused
         * the UI to show (and act on) a different value than the one
         * persisted until DataStore emitted.
         */
        val DEFAULT_ALBUM_CREATION_PATH: String =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath
        const val DEFAULT_UNFAVORITE_REMOVES_FROM_BAR = false
        const val DEFAULT_HIDE_SKIP_BUTTON = false
        const val DEFAULT_VIDEO_SPEED = 1.0f
        const val DEFAULT_SCREENSHOT_JPEG_QUALITY = "90"
        val DEFAULT_ACCENT_COLOR_KEY: String get() = predefinedAccentColors.first().key

        private val KEY_DEFAULT_ALBUM_PATH = stringPreferencesKey("default_album_creation_path")
    }

    /**
     * Corruption-safe view of the store: an unreadable/corrupt file yields
     * empty preferences (i.e. the fail-closed defaults below) instead of
     * crashing every collector. Non-IO errors still propagate.
     */
    private val data: Flow<Preferences> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }

    private object PreferencesKeys {
        val THEME = stringPreferencesKey("theme")
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val APP_LOCALE = stringPreferencesKey("app_locale")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val COMPACT_FOLDER_VIEW = booleanPreferencesKey("compact_folder_view")
        val HIDE_FILENAME = booleanPreferencesKey("hide_filename")
        val INVERT_SWIPE = booleanPreferencesKey("invert_swipe")
        val FULL_SCREEN_SWIPE = booleanPreferencesKey("full_screen_swipe")
        val FOLDER_SELECTION_MODE = stringPreferencesKey("folder_selection_mode")
        val PREVIOUS_BUCKETS = stringPreferencesKey("previous_buckets")
        val SUMMARY_VIEW_MODE = stringPreferencesKey("summary_view_mode")
        val PROCESSED_MEDIA_PATHS = stringPreferencesKey("processed_media_paths")
        val MONTH_PENDING = stringPreferencesKey("month_pending_changes")
        val MONTH_RESUME = stringPreferencesKey("month_session_resume")
        val REMEMBER_PROCESSED_MEDIA = booleanPreferencesKey("remember_processed_media")
        val SOURCE_FAVORITE_FOLDERS = stringPreferencesKey("source_favorite_folders")
        val TARGET_FAVORITE_FOLDERS = stringPreferencesKey("target_favorite_folders")
        val SHOW_FAVORITES_FIRST_IN_SETUP = booleanPreferencesKey("show_favorites_first_in_setup")
        val SEARCH_AUTOFOCUS_ENABLED = booleanPreferencesKey("search_autofocus_enabled")
        val SKIP_PARTIAL_EXPANSION = booleanPreferencesKey("expand_summary_sheet") // Renamed, key kept for migration
        val USE_FULL_SCREEN_SUMMARY_SHEET = booleanPreferencesKey("use_full_screen_summary_sheet")
        val FOLDER_BAR_LAYOUT = stringPreferencesKey("folder_bar_layout")
        val FOLDER_NAME_LAYOUT = stringPreferencesKey("folder_name_layout")
        val USE_LEGACY_FOLDER_ICONS = booleanPreferencesKey("use_legacy_folder_icons")
        val ADD_FOLDER_FOCUS_TARGET = stringPreferencesKey("add_folder_focus_target")
        val SWIPE_SENSITIVITY = stringPreferencesKey("swipe_sensitivity")
        val PERMANENTLY_SORTED_FOLDERS = stringPreferencesKey("permanently_sorted_folders")
        val ADD_FAVORITE_TO_TARGET_BY_DEFAULT = booleanPreferencesKey("add_favorite_to_target_by_default")
        val HINT_ON_EXISTING_FOLDER_NAME = booleanPreferencesKey("hint_on_existing_folder_name")
        val USE_DYNAMIC_COLORS = booleanPreferencesKey("use_dynamic_colors")
        val ACCENT_COLOR_KEY = stringPreferencesKey("accent_color_key")
        val BOTTOM_BAR_EXPANDED = booleanPreferencesKey("bottom_bar_expanded")
        val UNFAVORITE_REMOVES_FROM_BAR = booleanPreferencesKey("unfavorite_removes_from_bar")
        val HAS_RUN_DUPLICATE_SCAN_ONCE = booleanPreferencesKey("has_run_duplicate_scan_once")
        val SCREENSHOT_DELETES_VIDEO = booleanPreferencesKey("screenshot_deletes_video")
        val SCREENSHOT_JPEG_QUALITY = stringPreferencesKey("screenshot_jpeg_quality")
        val SIMILARITY_THRESHOLD_LEVEL = stringPreferencesKey("similarity_threshold_level")
        val HIDE_SWIPER_SKIP_BUTTON = booleanPreferencesKey("hide_swiper_skip_button")
        val DUPLICATE_SCAN_SCOPE = stringPreferencesKey("duplicate_scan_scope")
        val DUPLICATE_SCAN_INCLUDE_LIST = stringPreferencesKey("duplicate_scan_include_list")
        val DUPLICATE_SCAN_EXCLUDE_LIST = stringPreferencesKey("duplicate_scan_exclude_list")
        val SWIPE_DOWN_ACTION = stringPreferencesKey("swipe_down_action")

        val DEFAULT_VIDEO_SPEED = floatPreferencesKey("default_video_speed")

        // Dialog Confirmation Preferences
        val SHOW_CONFIRM_MARK_AS_SORTED = booleanPreferencesKey("show_confirm_mark_as_sorted")
        val SHOW_CONFIRM_RESET_ALL_HISTORY = booleanPreferencesKey("show_confirm_reset_all_history")
        val SHOW_CONFIRM_FORGET_FOLDER = booleanPreferencesKey("show_confirm_forget_folder")
        val SHOW_CONFIRM_RESET_SOURCE_FAVS = booleanPreferencesKey("show_confirm_reset_source_favs")
        val SHOW_CONFIRM_RESET_TARGET_FAVS = booleanPreferencesKey("show_confirm_reset_target_favs")
        val SHOW_CONFIRM_DELETE_ALL_EXACT = booleanPreferencesKey("show_confirm_delete_all_exact")
        val UNSELECT_ALL_IN_SEARCH_SCOPE = stringPreferencesKey("unselect_all_in_search_scope")
    }

    val themeFlow: Flow<AppTheme> = data
        .map { preferences ->
            val themeName = preferences[PreferencesKeys.THEME] ?: AppTheme.SYSTEM.name
            try {
                AppTheme.valueOf(themeName)
            } catch (e: IllegalArgumentException) {
                AppTheme.SYSTEM
            }
        }

    /**
     * Color theme (palette). Absent/invalid stored value resolves to
     * CLASSIC, whose schemes and dynamic/accent behaviour are exactly the
     * pre-redesign ones, so existing users keep their colors and their
     * stored dynamic/accent choices untouched until they pick a theme.
     */
    val colorThemeFlow: Flow<AppColorTheme> = data
        .map { preferences -> resolveAppColorTheme(preferences[PreferencesKeys.COLOR_THEME]) }

    val appLocaleFlow: Flow<AppLocale> = data
        .map { preferences ->
            val localeName = preferences[PreferencesKeys.APP_LOCALE] ?: AppLocale.SYSTEM.name
            try {
                AppLocale.valueOf(localeName)
            } catch (e: IllegalArgumentException) {
                AppLocale.SYSTEM
            }
        }

    val useDynamicColorsFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.USE_DYNAMIC_COLORS] ?: true
        }

    val accentColorKeyFlow: Flow<String> = data
        .map { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR_KEY]?.takeIf { key -> predefinedAccentColors.any { it.key == key } }
                ?: DEFAULT_ACCENT_COLOR_KEY
        }

    val isOnboardingCompletedFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] ?: false
        }

    val compactFolderViewFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.COMPACT_FOLDER_VIEW] ?: false
        }

    val hideFilenameFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_FILENAME] ?: false
        }

    val invertSwipeFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.INVERT_SWIPE] ?: false
        }

    // Default on: a Keep/Delete swipe may start in the empty area
    // beside the card, not only on the image itself. An explicit
    // stored false (user turned it off in Settings) still wins.
    val fullScreenSwipeFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.FULL_SCREEN_SWIPE] ?: true
        }

    val folderSelectionModeFlow: Flow<FolderSelectionMode> = data
        .map { preferences ->
            val name = preferences[PreferencesKeys.FOLDER_SELECTION_MODE]
                ?: FolderSelectionMode.REMEMBER.name
            FolderSelectionMode.valueOf(name)
        }.catch { _ ->
            emit(FolderSelectionMode.REMEMBER)
        }

    val previouslySelectedBucketsFlow: Flow<List<String>> = data
        .map { preferences -> preferences[PreferencesKeys.PREVIOUS_BUCKETS] ?: "" }
        .distinctUntilChanged()
        .map { bucketString -> StringSetCodec.decode(bucketString).toList() }

    val summaryViewModeFlow: Flow<SummaryViewMode> = data
        .map { preferences ->
            val modeName =
                preferences[PreferencesKeys.SUMMARY_VIEW_MODE] ?: SummaryViewMode.LIST.name
            try {
                SummaryViewMode.valueOf(modeName)
            } catch (e: IllegalArgumentException) {
                SummaryViewMode.LIST
            }
        }

    val rememberProcessedMediaFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.REMEMBER_PROCESSED_MEDIA] ?: true
        }

    val unfavoriteRemovesFromBarFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.UNFAVORITE_REMOVES_FROM_BAR] ?: DEFAULT_UNFAVORITE_REMOVES_FROM_BAR
        }

    val hideSkipButtonFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_SWIPER_SKIP_BUTTON] ?: DEFAULT_HIDE_SKIP_BUTTON
        }

    // distinctUntilChanged on the raw string BEFORE parsing: every
    // DataStore edit re-emits all preferences, and re-splitting /
    // re-decoding these potentially large values on unrelated writes
    // (e.g. each pending persist) is O(library) work per swipe (R5).
    val processedMediaPathsFlow: Flow<Set<String>> = data
        .map { preferences -> preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: "" }
        .distinctUntilChanged()
        .map { pathsString ->
            StringSetCodec.decode(pathsString)
        }

    /**
     * Saved not-yet-applied month decisions: "yyyy-MM" -> encoded
     * MonthPendingRecord strings (see MonthPendingCodec). Decoding is
     * partial (S1): months before a corrupt entry stay readable, the
     * corrupt tail is never restored (no decision is invented) but is
     * preserved verbatim on rewrites; see [hasSavedMonthPendingFlow]
     * for its mere presence.
     */
    val monthPendingFlow: Flow<Map<String, Set<String>>> = data
        .map { preferences -> preferences[PreferencesKeys.MONTH_PENDING] ?: "" }
        .distinctUntilChanged()
        .map { encoded -> MonthPendingCodec.decodeMap(encoded) }

    /**
     * True when any month-pending data is stored, including an
     * unreadable corrupt remainder that [monthPendingFlow] cannot
     * show: the global reset must stay reachable to clear it (R1).
     */
    val hasSavedMonthPendingFlow: Flow<Boolean> = data
        .map { preferences -> !preferences[PreferencesKeys.MONTH_PENDING].isNullOrEmpty() }
        .distinctUntilChanged()

    /**
     * Durable month-session cursors by "monthKey|filter" (see
     * MonthResumeCodec). Partial decode like pending: corrupt entries
     * never restore a cursor, readable months survive.
     */
    val monthResumeFlow: Flow<Map<String, MonthResumeState>> = data
        .map { preferences -> preferences[PreferencesKeys.MONTH_RESUME] ?: "" }
        .distinctUntilChanged()
        .map { encoded -> MonthResumeCodec.decodeMap(encoded) }

    /** True when any resume data is stored, including a corrupt tail. */
    /** True when any processed data is stored, even if corrupt. */
    val hasSavedProcessedFlow: Flow<Boolean> = data
        .map { preferences ->
            !preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS].isNullOrEmpty()
        }
        .distinctUntilChanged()

    val hasSavedMonthResumeFlow: Flow<Boolean> = data
        .map { preferences -> !preferences[PreferencesKeys.MONTH_RESUME].isNullOrEmpty() }
        .distinctUntilChanged()

    val sourceFavoriteFoldersFlow: Flow<Set<String>> = data
        // Raw distinctUntilChanged (R5): every DataStore edit (e.g.
        // each pending persist) re-emits all preferences; without it
        // each one re-parsed the favorites and restarted the folder
        // observers even though the favorites never changed.
        .map { preferences -> preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: "" }
        .distinctUntilChanged()
        .map { favoritesString ->
            StringSetCodec.decode(favoritesString)
        }

    val targetFavoriteFoldersFlow: Flow<Set<String>> = data
        // Raw distinctUntilChanged (R5): every DataStore edit (e.g.
        // each pending persist) re-emits all preferences; without it
        // each one re-parsed the favorites and restarted the folder
        // observers even though the favorites never changed.
        .map { preferences -> preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: "" }
        .distinctUntilChanged()
        .map { favoritesString ->
            StringSetCodec.decode(favoritesString)
        }

    val permanentlySortedFoldersFlow: Flow<Set<String>> = data
        .map { preferences ->
            preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
        }
        .distinctUntilChanged()
        .map { pathsString -> StringSetCodec.decode(pathsString) }

    val hasRunDuplicateScanOnceFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.HAS_RUN_DUPLICATE_SCAN_ONCE] ?: false
        }

    val addFavoriteToTargetByDefaultFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.ADD_FAVORITE_TO_TARGET_BY_DEFAULT] ?: true
        }

    val hintOnExistingFolderNameFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.HINT_ON_EXISTING_FOLDER_NAME] ?: true
        }

    val showFavoritesFirstInSetupFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_FAVORITES_FIRST_IN_SETUP] ?: true
        }

    val defaultAlbumCreationPathFlow: Flow<String> = data
        .map { preferences ->
            preferences[KEY_DEFAULT_ALBUM_PATH]?.takeIf { it.isNotBlank() } ?: DEFAULT_ALBUM_CREATION_PATH
        }

    val searchAutofocusEnabledFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.SEARCH_AUTOFOCUS_ENABLED] ?: false
        }

    val skipPartialExpansionFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.SKIP_PARTIAL_EXPANSION] ?: true
        }

    val useFullScreenSummarySheetFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.USE_FULL_SCREEN_SUMMARY_SHEET] ?: false
        }

    val folderBarLayoutFlow: Flow<FolderBarLayout> = data
        .map { preferences ->
            val layoutName =
                preferences[PreferencesKeys.FOLDER_BAR_LAYOUT] ?: FolderBarLayout.HORIZONTAL.name
            try {
                FolderBarLayout.valueOf(layoutName)
            } catch (e: IllegalArgumentException) {
                FolderBarLayout.HORIZONTAL
            }
        }

    val folderNameLayoutFlow: Flow<FolderNameLayout> = data
        .map { preferences ->
            val layoutName =
                preferences[PreferencesKeys.FOLDER_NAME_LAYOUT] ?: FolderNameLayout.ABOVE.name
            try {
                FolderNameLayout.valueOf(layoutName)
            } catch (e: IllegalArgumentException) {
                FolderNameLayout.ABOVE
            }
        }

    val useLegacyFolderIconsFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.USE_LEGACY_FOLDER_ICONS] ?: false
        }

    val addFolderFocusTargetFlow: Flow<AddFolderFocusTarget> = data
        .map { preferences ->
            val targetName = preferences[PreferencesKeys.ADD_FOLDER_FOCUS_TARGET] ?: AddFolderFocusTarget.SEARCH_PATH.name
            try {
                AddFolderFocusTarget.valueOf(targetName)
            } catch (e: IllegalArgumentException) {
                AddFolderFocusTarget.SEARCH_PATH
            }
        }

    val swipeSensitivityFlow: Flow<SwipeSensitivity> = data
        .map { preferences ->
            val sensitivityName = preferences[PreferencesKeys.SWIPE_SENSITIVITY] ?: SwipeSensitivity.MEDIUM.name
            try {
                SwipeSensitivity.valueOf(sensitivityName)
            } catch (e: IllegalArgumentException) {
                SwipeSensitivity.MEDIUM
            }
        }

    val swipeDownActionFlow: Flow<SwipeDownAction> = data
        .map { preferences ->
            val actionName = preferences[PreferencesKeys.SWIPE_DOWN_ACTION] ?: SwipeDownAction.NONE.name
            try {
                SwipeDownAction.valueOf(actionName)
            } catch (e: IllegalArgumentException) {
                SwipeDownAction.NONE
            }
        }

    val bottomBarExpandedFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.BOTTOM_BAR_EXPANDED] ?: false
        }

    val defaultVideoSpeedFlow: Flow<Float> = data
        .map { preferences ->
            sanitizeVideoSpeed(preferences[PreferencesKeys.DEFAULT_VIDEO_SPEED])
        }

    val screenshotDeletesVideoFlow: Flow<Boolean> = data
        .map { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_DELETES_VIDEO] ?: false
        }

    val screenshotJpegQualityFlow: Flow<String> = data
        .map { preferences ->
            sanitizeJpegQuality(preferences[PreferencesKeys.SCREENSHOT_JPEG_QUALITY])
        }

    val similarityThresholdLevelFlow: Flow<SimilarityThresholdLevel> = data
        .map { preferences ->
            val levelName = preferences[PreferencesKeys.SIMILARITY_THRESHOLD_LEVEL] ?: SimilarityThresholdLevel.BALANCED.name
            try {
                SimilarityThresholdLevel.valueOf(levelName)
            } catch (e: IllegalArgumentException) {
                // Corrupt value: strictest level, never widen similarity.
                SimilarityThresholdLevel.STRICT
            }
        }

    val duplicateScanScopeFlow: Flow<DuplicateScanScope> = data
        .map { preferences ->
            val scopeName = preferences[PreferencesKeys.DUPLICATE_SCAN_SCOPE] ?: DuplicateScanScope.ALL_FILES.name
            try {
                DuplicateScanScope.valueOf(scopeName)
            } catch (e: IllegalArgumentException) {
                // Corrupt value: fail closed. INCLUDE_LIST with an empty
                // list scans nothing instead of the whole storage.
                DuplicateScanScope.INCLUDE_LIST
            }
        }

    val duplicateScanIncludeListFlow: Flow<Set<String>> = data
        .map { preferences -> preferences[PreferencesKeys.DUPLICATE_SCAN_INCLUDE_LIST] ?: "" }
        .distinctUntilChanged()
        .map { listString -> StringSetCodec.decode(listString) }

    val duplicateScanExcludeListFlow: Flow<Set<String>> = data
        .map { preferences -> preferences[PreferencesKeys.DUPLICATE_SCAN_EXCLUDE_LIST] ?: "" }
        .distinctUntilChanged()
        .map { listString -> StringSetCodec.decode(listString) }


    // Dialog Confirmation Flows.
    // Confirmations for destructive/irreversible actions are mandatory:
    // a legacy stored dont-ask-again value (false) is ignored, and the
    // setters below only clear the legacy key.
    val showConfirmMarkAsSortedFlow: Flow<Boolean> = data
        .map { true }

    val showConfirmResetAllHistoryFlow: Flow<Boolean> = data
        .map { true }

    val showConfirmForgetFolderFlow: Flow<Boolean> = data
        .map { true }

    val showConfirmResetSourceFavsFlow: Flow<Boolean> = data
        .map { true }

    val showConfirmResetTargetFavsFlow: Flow<Boolean> = data
        .map { true }

    val showConfirmDeleteAllExactFlow: Flow<Boolean> = data
        .map { true }

    val unselectAllInSearchScopeFlow: Flow<UnselectScanScope> = data
        .map { preferences ->
            val scopeName = preferences[PreferencesKeys.UNSELECT_ALL_IN_SEARCH_SCOPE] ?: UnselectScanScope.GLOBAL.name
            try {
                UnselectScanScope.valueOf(scopeName)
            } catch (e: IllegalArgumentException) {
                UnselectScanScope.VISIBLE_ONLY
            }
        }

    suspend fun setTheme(theme: AppTheme) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME] = theme.name
        }
    }

    /**
     * Explicit theme selection also sets dynamic colors to the theme's
     * intended default (CURRENT follows the system palette; CLASSIC and
     * the curated palettes show their own colors). The user can flip the
     * dynamic toggle afterwards; accent choice is never touched.
     */
    suspend fun setColorTheme(colorTheme: AppColorTheme) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLOR_THEME] = colorTheme.name
            preferences[PreferencesKeys.USE_DYNAMIC_COLORS] = colorTheme.dynamicColorsOnSelect
        }
    }

    suspend fun setAppLocale(locale: AppLocale) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_LOCALE] = locale.name
        }
    }

    suspend fun setUseDynamicColors(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_DYNAMIC_COLORS] = enabled
        }
    }

    suspend fun setAccentColorKey(key: String) {
        if (predefinedAccentColors.none { it.key == key }) return
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR_KEY] = key
        }
    }

    suspend fun setOnboardingCompleted() {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] = true
        }
    }

    suspend fun setCompactFolderView(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.COMPACT_FOLDER_VIEW] = enabled
        }
    }

    suspend fun setHideFilename(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIDE_FILENAME] = enabled
        }
    }

    suspend fun setInvertSwipe(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.INVERT_SWIPE] = enabled
        }
    }

    suspend fun setFullScreenSwipe(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_SCREEN_SWIPE] = enabled
        }
    }

    suspend fun setFolderSelectionMode(mode: FolderSelectionMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_SELECTION_MODE] = mode.name
        }
    }

    suspend fun savePreviouslySelectedBuckets(bucketIds: List<String>) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.PREVIOUS_BUCKETS] =
                StringSetCodec.encode(bucketIds.toSet())
        }
    }

    suspend fun setSummaryViewMode(mode: SummaryViewMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUMMARY_VIEW_MODE] = mode.name
        }
    }

    suspend fun setRememberProcessedMedia(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.REMEMBER_PROCESSED_MEDIA] = enabled
        }
    }

    suspend fun setUnfavoriteRemovesFromBar(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.UNFAVORITE_REMOVES_FROM_BAR] = enabled
        }
    }

    suspend fun setHideSkipButton(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIDE_SWIPER_SKIP_BUTTON] = enabled
        }
    }

    suspend fun addProcessedMediaPaths(mediaPaths: Set<String>) {
        if (mediaPaths.isEmpty()) return
        context.dataStore.edit { preferences ->
            val currentPaths = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            val pathsSet = StringSetCodec.decodeForWrite(currentPaths) + mediaPaths
            val encoded = StringSetCodec.encode(pathsSet)
            // Never report an apply as successful if the processed
            // identity did not round-trip (comma/unicode filenames).
            check(StringSetCodec.decode(encoded).containsAll(mediaPaths)) {
                "Processed paths did not round-trip"
            }
            preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] = encoded
        }
    }

    /**
     * Global history reset (R12): forgets every processed mark AND every
     * saved month pending decision, atomically in one edit. A reset that
     * left pending behind would resurrect decided-but-not-applied items
     * on re-entering their month, so "reset" would not mean reset.
     * Callers are only the explicit global-reset actions (swiper and
     * settings, both behind confirmation); scoped forget/redo use
     * [removeProcessedMediaPaths] / [removeProcessedMediaPathsInFolder]
     * and never touch pending of other scopes.
     */
    suspend fun clearProcessedMediaPaths() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.PROCESSED_MEDIA_PATHS)
            preferences.remove(PreferencesKeys.MONTH_PENDING)
            preferences.remove(PreferencesKeys.MONTH_RESUME)
        }
    }

    suspend fun removeProcessedMediaPathsInFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentPaths = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            if (currentPaths.isNotEmpty()) {
                val newPaths = StringSetCodec.encode(
                    StringSetCodec.decodeForWrite(currentPaths).filter { path ->
                        val parent = try { File(path).parent } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                        parent != folderPath
                    }.toSet()
                )
                preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] = newPaths
            }
        }
    }

    /** Forgets the processed mark of exactly [ids] (redo-this-month). */
    suspend fun removeProcessedMediaPaths(ids: Set<String>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { preferences ->
            val currentPaths = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            if (currentPaths.isNotEmpty()) {
                preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] =
                    StringSetCodec.encode(
                        StringSetCodec.decodeForWrite(currentPaths) - ids
                    )
            }
        }
    }

    private fun putMonthResume(
        preferences: androidx.datastore.preferences.core.MutablePreferences,
        encoded: String
    ) {
        if (encoded.isEmpty()) {
            preferences.remove(PreferencesKeys.MONTH_RESUME)
        } else {
            preferences[PreferencesKeys.MONTH_RESUME] = encoded
        }
    }

    /** Saves one month-session cursor; other months/scopes survive. */
    suspend fun saveMonthResume(state: MonthResumeState) {
        context.dataStore.edit { preferences ->
            putMonthResume(
                preferences,
                MonthResumeCodec.mergeIntoEncodedMap(
                    preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                    state
                )
            )
        }
    }

    /**
     * Atomic pending + cursor write: a decision and the exact place
     * it left the session land together, so process death/reboot can
     * never restore one without the other.
     */
    suspend fun saveMonthPendingAndResume(
        monthKey: String,
        records: Set<String>,
        scopeItemIds: Set<String>?,
        resumeState: MonthResumeState,
        processedRemovalIds: Set<String> = emptySet(),
        scrubItemIds: Set<String> = emptySet()
    ) {
        context.dataStore.edit { preferences ->
            val encodedPending = MonthPendingCodec.mergeIntoEncodedMap(
                preferences[PreferencesKeys.MONTH_PENDING] ?: "",
                monthKey, records, scopeItemIds
            )
            if (encodedPending.isEmpty()) {
                preferences.remove(PreferencesKeys.MONTH_PENDING)
            } else {
                preferences[PreferencesKeys.MONTH_PENDING] = encodedPending
            }
            var encodedResume = MonthResumeCodec.mergeIntoEncodedMap(
                preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                resumeState
            )
            if (scrubItemIds.isNotEmpty()) {
                // Only items actually discarded/reverted: stale
                // skip/exclusion state for them must not resurface
                // under another filter of the same month. Unrelated
                // skipped items in other filters are untouched.
                encodedResume = MonthResumeCodec.scrubIdsFromEncodedMap(
                    encodedResume, monthKey, scrubItemIds, resumeState.key
                )
            }
            putMonthResume(preferences, encodedResume)
            // Explicit re-decision of an already-applied item removes
            // its processed mark in the same edit, so the new pending
            // decision is not discarded as stale on restore.
            if (processedRemovalIds.isNotEmpty()) {
                val currentPaths =
                    preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
                if (currentPaths.isNotEmpty()) {
                    preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] =
                        StringSetCodec.encode(
                            StringSetCodec.decodeForWrite(currentPaths) -
                                processedRemovalIds
                        )
                }
            }
        }
    }

    /**
     * Atomic redo: forget processed + scoped pending + this filter's
     * cursor. Other filters keep their cursor/pending/processed.
     */
    suspend fun redoMonthSession(
        monthKey: String,
        scopeItemIds: Set<String>?,
        forgetProcessedIds: Set<String>,
        filter: MediaTypeFilter
    ) {
        context.dataStore.edit { preferences ->
            if (forgetProcessedIds.isNotEmpty()) {
                val currentPaths =
                    preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
                if (currentPaths.isNotEmpty()) {
                    preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] =
                        StringSetCodec.encode(
                            StringSetCodec.decodeForWrite(currentPaths) -
                                forgetProcessedIds
                        )
                }
            }
            val encodedPending = MonthPendingCodec.mergeIntoEncodedMap(
                preferences[PreferencesKeys.MONTH_PENDING] ?: "",
                monthKey, emptySet(), scopeItemIds
            )
            if (encodedPending.isEmpty()) {
                preferences.remove(PreferencesKeys.MONTH_PENDING)
            } else {
                preferences[PreferencesKeys.MONTH_PENDING] = encodedPending
            }
            var encodedResume = MonthResumeCodec.clearFromEncodedMap(
                preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                monthKey, filter
            )
            if (scopeItemIds != null) {
                encodedResume = MonthResumeCodec.scrubIdsFromEncodedMap(
                    encodedResume, monthKey, scopeItemIds
                )
            }
            putMonthResume(preferences, encodedResume)
        }
    }

    /**
     * Atomic scoped pending clear plus cursor update/removal, used
     * after a successful apply and by redo. [resumeState] null with
     * [clearResumeForMonth] removes every scope of the month;
     * [clearResumeFilter] removes only that scope.
     */
    suspend fun clearMonthPendingAndResume(
        monthKey: String,
        scopeItemIds: Set<String>?,
        resumeState: MonthResumeState? = null,
        clearResumeForMonth: Boolean = false,
        clearResumeFilter: MediaTypeFilter? = null,
        scrubItemIds: Set<String> = emptySet()
    ) {
        context.dataStore.edit { preferences ->
            val encodedPending = MonthPendingCodec.mergeIntoEncodedMap(
                preferences[PreferencesKeys.MONTH_PENDING] ?: "",
                monthKey, emptySet(), scopeItemIds
            )
            if (encodedPending.isEmpty()) {
                preferences.remove(PreferencesKeys.MONTH_PENDING)
            } else {
                preferences[PreferencesKeys.MONTH_PENDING] = encodedPending
            }
            var encodedResume = preferences[PreferencesKeys.MONTH_RESUME] ?: ""
            if (clearResumeForMonth) {
                encodedResume = MonthResumeCodec.clearFromEncodedMap(
                    encodedResume, monthKey
                )
            } else if (clearResumeFilter != null) {
                encodedResume = MonthResumeCodec.clearFromEncodedMap(
                    encodedResume, monthKey, clearResumeFilter
                )
            }
            if (resumeState != null) {
                encodedResume = MonthResumeCodec.mergeIntoEncodedMap(
                    encodedResume, resumeState
                )
            }
            if (scrubItemIds.isNotEmpty()) {
                encodedResume = MonthResumeCodec.scrubIdsFromEncodedMap(
                    encodedResume, monthKey, scrubItemIds, resumeState?.key
                )
            }
            putMonthResume(preferences, encodedResume)
        }
    }

    /** Removes cursor state for one month scope, or all its scopes. */
    suspend fun clearMonthResume(
        monthKey: String,
        filter: MediaTypeFilter? = null
    ) {
        context.dataStore.edit { preferences ->
            putMonthResume(
                preferences,
                MonthResumeCodec.clearFromEncodedMap(
                    preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                    monthKey, filter
                )
            )
        }
    }

    /** Deactivates every stale active cursor (folder session start). */
    suspend fun deactivateAllMonthResume(beforeMillis: Long) {
        context.dataStore.edit { preferences ->
            putMonthResume(
                preferences,
                MonthResumeCodec.deactivateAllInEncodedMap(
                    preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                    beforeMillis
                )
            )
        }
    }

    /** Intentional exit to home: keep cursor, stop auto-resume. */
    suspend fun deactivateMonthResume(
        monthKey: String,
        filter: MediaTypeFilter
    ) {
        context.dataStore.edit { preferences ->
            putMonthResume(
                preferences,
                MonthResumeCodec.deactivateInEncodedMap(
                    preferences[PreferencesKeys.MONTH_RESUME] ?: "",
                    monthKey, filter
                )
            )
        }
    }

    /**
     * One atomic pending migration after the month-grouping change to
     * capture date: records move to their item's current month key so
     * swiper restore finds them. Recomputed inside the DataStore edit
     * from the stored string, so a concurrent scoped persist cannot be
     * overwritten by a stale snapshot. No-op (and no edit) when there
     * is no saved pending or nothing would move.
     */
    suspend fun reconcileMonthPending(itemMonthKeys: Map<String, String>) {
        if (itemMonthKeys.isEmpty()) return
        val current = data.first()
        val currentPending = current[PreferencesKeys.MONTH_PENDING] ?: ""
        val currentResume = current[PreferencesKeys.MONTH_RESUME] ?: ""
        if (MonthPendingCodec.reconcileEncodedMap(currentPending, itemMonthKeys) ==
            currentPending &&
            MonthResumeCodec.reconcileEncodedMap(currentResume, itemMonthKeys) ==
            currentResume
        ) return
        context.dataStore.edit { preferences ->
            val encodedPending = preferences[PreferencesKeys.MONTH_PENDING] ?: ""
            val reconciledPending =
                MonthPendingCodec.reconcileEncodedMap(encodedPending, itemMonthKeys)
            if (reconciledPending != encodedPending) {
                if (reconciledPending.isEmpty()) {
                    preferences.remove(PreferencesKeys.MONTH_PENDING)
                } else {
                    preferences[PreferencesKeys.MONTH_PENDING] = reconciledPending
                }
            }
            val encodedResume = preferences[PreferencesKeys.MONTH_RESUME] ?: ""
            val reconciledResume =
                MonthResumeCodec.reconcileEncodedMap(encodedResume, itemMonthKeys)
            if (reconciledResume != encodedResume) {
                putMonthResume(preferences, reconciledResume)
            }
        }
    }

    suspend fun resetOnboarding() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.ONBOARDING_COMPLETED)
        }
    }

    suspend fun addSourceFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                setOf(folderPath)
            } else {
                StringSetCodec.decodeForWrite(currentFavorites).toMutableSet().apply {
                    add(folderPath)
                }
            }
            preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] = StringSetCodec.encode(favoritesSet)
        }
    }

    suspend fun addTargetFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                setOf(folderPath)
            } else {
                StringSetCodec.decodeForWrite(currentFavorites).toMutableSet().apply {
                    add(folderPath)
                }
            }
            preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = StringSetCodec.encode(favoritesSet)
        }
    }

    suspend fun addTargetFavoriteFolders(folderPaths: Set<String>) {
        if (folderPaths.isEmpty()) return
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                folderPaths
            } else {
                StringSetCodec.decodeForWrite(currentFavorites).toMutableSet().apply {
                    addAll(folderPaths)
                }
            }
            preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = StringSetCodec.encode(favoritesSet)
        }
    }

    suspend fun removeSourceFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: ""
            if (currentFavorites.isNotEmpty()) {
                val favoritesSet = StringSetCodec.decodeForWrite(currentFavorites) - folderPath
                preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] = StringSetCodec.encode(favoritesSet)
            }
        }
    }

    suspend fun removeTargetFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            if (currentFavorites.isNotEmpty()) {
                val favoritesSet = StringSetCodec.decodeForWrite(currentFavorites) - folderPath
                preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = StringSetCodec.encode(favoritesSet)
            }
        }
    }

    suspend fun clearAllSourceFavorites() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.SOURCE_FAVORITE_FOLDERS)
        }
    }

    suspend fun clearAllTargetFavorites() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.TARGET_FAVORITE_FOLDERS)
        }
    }

    suspend fun setShowFavoritesFirstInSetup(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_FAVORITES_FIRST_IN_SETUP] = enabled
        }
    }

    suspend fun setDefaultAlbumCreationPath(path: String) {
        if (path.isBlank()) return
        context.dataStore.edit { preferences ->
            preferences[KEY_DEFAULT_ALBUM_PATH] = path.trim()
        }
    }

    suspend fun setSearchAutofocusEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SEARCH_AUTOFOCUS_ENABLED] = enabled
        }
    }

    suspend fun setSkipPartialExpansion(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SKIP_PARTIAL_EXPANSION] = enabled
        }
    }

    suspend fun setUseFullScreenSummarySheet(useFullScreen: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_FULL_SCREEN_SUMMARY_SHEET] = useFullScreen
        }
    }

    suspend fun setFolderBarLayout(layout: FolderBarLayout) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_BAR_LAYOUT] = layout.name
        }
    }

    suspend fun setFolderNameLayout(layout: FolderNameLayout) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_NAME_LAYOUT] = layout.name
        }
    }

    suspend fun setUseLegacyFolderIcons(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_LEGACY_FOLDER_ICONS] = enabled
        }
    }

    suspend fun setAddFolderFocusTarget(target: AddFolderFocusTarget) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ADD_FOLDER_FOCUS_TARGET] = target.name
        }
    }

    suspend fun setSwipeSensitivity(sensitivity: SwipeSensitivity) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SWIPE_SENSITIVITY] = sensitivity.name
        }
    }

    suspend fun setSwipeDownAction(action: SwipeDownAction) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SWIPE_DOWN_ACTION] = action.name
        }
    }

    suspend fun setBottomBarExpanded(isExpanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.BOTTOM_BAR_EXPANDED] = isExpanded
        }
    }

    suspend fun setDefaultVideoSpeed(speed: Float) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_VIDEO_SPEED] = sanitizeVideoSpeed(speed)
        }
    }

    suspend fun setScreenshotDeletesVideo(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_DELETES_VIDEO] = enabled
        }
    }

    suspend fun setScreenshotJpegQuality(quality: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_JPEG_QUALITY] = sanitizeJpegQuality(quality)
        }
    }

    suspend fun setSimilarityThresholdLevel(level: SimilarityThresholdLevel) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SIMILARITY_THRESHOLD_LEVEL] = level.name
        }
    }

    suspend fun setDuplicateScanScope(scope: DuplicateScanScope) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DUPLICATE_SCAN_SCOPE] = scope.name
        }
    }

    suspend fun setDuplicateScanIncludeList(folders: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DUPLICATE_SCAN_INCLUDE_LIST] =
                StringSetCodec.encode(
                    folders.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                )
        }
    }

    suspend fun setDuplicateScanExcludeList(folders: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DUPLICATE_SCAN_EXCLUDE_LIST] =
                StringSetCodec.encode(
                    folders.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                )
        }
    }

    suspend fun setHasRunDuplicateScanOnce() {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HAS_RUN_DUPLICATE_SCAN_ONCE] = true
        }
    }

    suspend fun updateFolderPath(oldPath: String, newPath: String) {
        context.dataStore.edit { preferences ->
            val keysToUpdate = listOf(
                PreferencesKeys.SOURCE_FAVORITE_FOLDERS,
                PreferencesKeys.TARGET_FAVORITE_FOLDERS,
                PreferencesKeys.PREVIOUS_BUCKETS,
                KEY_DEFAULT_ALBUM_PATH,
                PreferencesKeys.PERMANENTLY_SORTED_FOLDERS,
                PreferencesKeys.DUPLICATE_SCAN_INCLUDE_LIST,
                PreferencesKeys.DUPLICATE_SCAN_EXCLUDE_LIST
            )

            keysToUpdate.forEach { key ->
                val currentValue = preferences[key] ?: return@forEach
                if (key == KEY_DEFAULT_ALBUM_PATH) {
                    if (currentValue == oldPath) preferences[key] = newPath
                } else {
                    val decoded = StringSetCodec.decodeForWrite(currentValue)
                    if (oldPath in decoded) {
                        preferences[key] = StringSetCodec.encode(
                            decoded.map {
                                if (it == oldPath) newPath else it
                            }.toSet()
                        )
                    }
                }
            }
        }
    }

    suspend fun addPermanentlySortedFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
            val set = StringSetCodec.decodeForWrite(current).toMutableSet()
            set.add(folderPath)
            preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] =
                StringSetCodec.encode(set)
        }
    }

    suspend fun removePermanentlySortedFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
            if (current.isNotEmpty()) {
                val set = StringSetCodec.decodeForWrite(current) - folderPath
                preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] =
                    StringSetCodec.encode(set)
            }
        }
    }

    suspend fun clearPermanentlySortedFolders() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.PERMANENTLY_SORTED_FOLDERS)
        }
    }

    suspend fun setAddFavoriteToTargetByDefault(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ADD_FAVORITE_TO_TARGET_BY_DEFAULT] = enabled
        }
    }

    suspend fun setHintOnExistingFolderName(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HINT_ON_EXISTING_FOLDER_NAME] = enabled
        }
    }

    // Dialog Confirmation Setters
    suspend fun setShowConfirmMarkAsSorted(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_MARK_AS_SORTED) }
    }

    suspend fun setShowConfirmResetAllHistory(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_RESET_ALL_HISTORY) }
    }

    suspend fun setShowConfirmForgetFolder(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_FORGET_FOLDER) }
    }

    suspend fun setShowConfirmResetSourceFavs(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_RESET_SOURCE_FAVS) }
    }

    suspend fun setShowConfirmResetTargetFavs(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_RESET_TARGET_FAVS) }
    }

    suspend fun setShowConfirmDeleteAllExact(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs.remove(PreferencesKeys.SHOW_CONFIRM_DELETE_ALL_EXACT) }
    }

    suspend fun resetDialogConfirmations() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_MARK_AS_SORTED)
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_RESET_ALL_HISTORY)
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_FORGET_FOLDER)
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_RESET_SOURCE_FAVS)
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_RESET_TARGET_FAVS)
            preferences.remove(PreferencesKeys.SHOW_CONFIRM_DELETE_ALL_EXACT)
        }
    }

    private fun sanitizeVideoSpeed(speed: Float?): Float =
        speed?.takeIf { it.isFinite() }?.coerceIn(0.25f, 4.0f) ?: DEFAULT_VIDEO_SPEED

    private fun sanitizeJpegQuality(quality: String?): String =
        quality?.toIntOrNull()?.coerceIn(1, 100)?.toString() ?: DEFAULT_SCREENSHOT_JPEG_QUALITY

    suspend fun setUnselectAllInSearchScope(scope: UnselectScanScope) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.UNSELECT_ALL_IN_SEARCH_SCOPE] = scope.name
        }
    }
}
