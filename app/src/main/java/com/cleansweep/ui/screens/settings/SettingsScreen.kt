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

import com.cleansweep.ui.icons.AppIcons

import com.cleansweep.util.Formatters
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cleansweep.R
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.AppLocale
import com.cleansweep.data.repository.DuplicateScanScope
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.FolderSelectionMode
import com.cleansweep.data.repository.SimilarityThresholdLevel
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.data.repository.UnselectScanScope
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.screens.session.rememberAppLocale
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.theme.AppColorTheme
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.colorThemeScheme
import com.cleansweep.ui.theme.withDynamicAccents
import com.cleansweep.ui.theme.isDark
import com.cleansweep.ui.theme.predefinedAccentColors
import com.cleansweep.util.rememberIsUsingGestureNavigation
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// Only four grouped-surface shapes exist; hoisted so LazyColumn rows
// do not allocate a new shape (and clip layer) per recomposition.
private val SettingsGroupShapeSingle = RoundedCornerShape(20.dp)
private val SettingsGroupShapeFirst = RoundedCornerShape(
    topStart = 20.dp, topEnd = 20.dp
)
private val SettingsGroupShapeLast = RoundedCornerShape(
    bottomStart = 20.dp, bottomEnd = 20.dp
)
private val SettingsGroupShapeMiddle = RoundedCornerShape(0.dp)

/**
 * Compact settings row from the approved proposal: title and a short
 * summary on the left, chevron on the right for actionable rows. Rows
 * live inside a grouped section surface with dividers, instead of every
 * setting being expanded with its own full-width field and large gaps.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsItem(
    title: AnnotatedString,
    summary: AnnotatedString,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val baseModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
    val modifier = when {
        onClick != null -> baseModifier.combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick
        )
        onLongClick != null -> baseModifier.pointerInput(Unit) {
            detectTapGestures(onLongPress = { onLongClick() })
        }
        else -> baseModifier
    }

    Row(
        modifier = modifier.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            if (summary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (onClick != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = AppIcons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingsItem(
    title: String,
    summary: String,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    SettingsItem(
        title = AnnotatedString(title),
        summary = AnnotatedString(summary),
        onClick = onClick,
        onLongClick = onLongClick
    )
}

@Composable
private fun CreditsLinkRow(title: String, summary: String, url: String) {
    val context = LocalContext.current
    val openDescription = stringResource(R.string.credits_open_link_desc, title)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { contentDescription = openDescription }
            .clickable(role = Role.Button) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: ActivityNotFoundException) {
                    // No browser available: credits stay readable in place.
                }
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = url.removePrefix("https://"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Icon(
            imageVector = AppIcons.AutoMirrored.Filled.ArrowForwardIos,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun CreditsSection() {
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Text(
            text = stringResource(R.string.credits_title),
            style = MaterialTheme.typography.titleMedium
        )
        CreditsLinkRow(
            title = stringResource(R.string.credits_maintainer_title),
            summary = stringResource(R.string.credits_maintainer_desc),
            url = "https://github.com/rizzonicola"
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        CreditsLinkRow(
            title = stringResource(R.string.credits_original_title),
            summary = stringResource(R.string.credits_original_desc),
            url = "https://github.com/loopotto/CleanSweep"
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        CreditsLinkRow(
            title = stringResource(R.string.credits_cleanify_title),
            summary = stringResource(R.string.credits_cleanify_desc),
            url = "https://github.com/mini-page/Cleanify"
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        CreditsLinkRow(
            title = stringResource(R.string.credits_license_title),
            summary = stringResource(R.string.credits_license_desc),
            url = "https://www.gnu.org/licenses/gpl-3.0.html"
        )
    }
}

private data class SettingContent(
    val titleRes: Int,
    val summaryAnnotated: AnnotatedString? = null,
    val keywords: List<String> = emptyList(),
    // Conditional rows (accent colour, duplicate folder list) are removed
    // from the section entirely when hidden: no empty grouped-surface row,
    // divider or gap is left behind.
    val visible: Boolean = true,
    val content: @Composable () -> Unit
)

private data class SettingSection(
    val titleRes: Int,
    val items: List<SettingContent>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateUp: () -> Unit,
    onNavigateToLibraries: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val debouncedSearchQuery by viewModel.debouncedSearchQuery.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val folderSearchState by viewModel.folderSearchManager.state.collectAsStateWithLifecycle()
    val displayedUnindexedFiles by viewModel.displayedUnindexedFiles.collectAsStateWithLifecycle()
    val currentTheme by viewModel.currentTheme.collectAsStateWithLifecycle()
    val colorTheme by viewModel.colorTheme.collectAsStateWithLifecycle()
    val currentLocale by viewModel.currentLocale.collectAsStateWithLifecycle()
    val useDynamicColors by viewModel.useDynamicColors.collectAsStateWithLifecycle()
    val accentColorKey by viewModel.accentColorKey.collectAsStateWithLifecycle()
    val compactFolderView by viewModel.compactFolderView.collectAsStateWithLifecycle()
    val hideFilename by viewModel.hideFilename.collectAsStateWithLifecycle()
    val invertSwipe by viewModel.invertSwipe.collectAsStateWithLifecycle()
    val fullScreenSwipe by viewModel.fullScreenSwipe.collectAsStateWithLifecycle()
    val folderSelectionMode by viewModel.folderSelectionMode.collectAsStateWithLifecycle()
    val rememberProcessedMedia by viewModel.rememberProcessedMedia.collectAsStateWithLifecycle()
    val unfavoriteRemovesFromBar by viewModel.unfavoriteRemovesFromBar.collectAsStateWithLifecycle()
    val hideSkipButton by viewModel.hideSkipButton.collectAsStateWithLifecycle()
    val defaultPath by viewModel.defaultAlbumCreationPath.collectAsStateWithLifecycle()
    val showFavoritesInSetup by viewModel.showFavoritesInSetup.collectAsStateWithLifecycle()
    val searchAutofocusEnabled by viewModel.searchAutofocusEnabled.collectAsStateWithLifecycle()
    val skipPartialExpansion by viewModel.skipPartialExpansion.collectAsStateWithLifecycle()
    val useFullScreenSummarySheet by viewModel.useFullScreenSummarySheet.collectAsStateWithLifecycle()
    val folderBarLayout by viewModel.folderBarLayout.collectAsStateWithLifecycle()
    val folderNameLayout by viewModel.folderNameLayout.collectAsStateWithLifecycle()
    val useLegacyFolderIcons by viewModel.useLegacyFolderIcons.collectAsStateWithLifecycle()
    val addFolderFocusTarget by viewModel.addFolderFocusTarget.collectAsStateWithLifecycle()
    val swipeSensitivity by viewModel.swipeSensitivity.collectAsStateWithLifecycle()
    val swipeDownAction by viewModel.swipeDownAction.collectAsStateWithLifecycle()
    val addFavoriteToTargetByDefault by viewModel.addFavoriteToTargetByDefault.collectAsStateWithLifecycle()
    val hintOnExistingFolderName by viewModel.hintOnExistingFolderName.collectAsStateWithLifecycle()
    val pathOptions = viewModel.standardAlbumDirectories
    val defaultVideoSpeed by viewModel.defaultVideoSpeed.collectAsStateWithLifecycle()
    val screenshotDeletesVideo by viewModel.screenshotDeletesVideo.collectAsStateWithLifecycle()
    val screenshotJpegQuality by viewModel.screenshotJpegQuality.collectAsStateWithLifecycle()
    val similarityThresholdLevel by viewModel.similarityThresholdLevel.collectAsStateWithLifecycle()
    val unselectAllInSearchScope by viewModel.unselectAllInSearchScope.collectAsStateWithLifecycle()

    val duplicateScanScope by viewModel.duplicateScanScope.collectAsStateWithLifecycle()
    val duplicateScanIncludeList by viewModel.duplicateScanIncludeList.collectAsStateWithLifecycle()
    val duplicateScanExcludeList by viewModel.duplicateScanExcludeList.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val appLocale = rememberAppLocale()

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }

    // Hoist the string resource to avoid calling it inside the callback
    val defaultExportFilename = stringResource(R.string.export_filename_default)
    val exportFavoritesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportTargetFavorites(it) }
    }

    val importFavoritesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importTargetFavorites(it) }
    }

    val isGestureMode = rememberIsUsingGestureNavigation()
    val supportsDynamicColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var settingsSearchFocused by remember { mutableStateOf(false) }
    var showAboutSortMediaDialog by remember { mutableStateOf(false) }
    var showFundingDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isSearchActive) {
        if (uiState.isSearchActive) {
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (uiState.isSearchActive) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::onSearchQueryChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .focusRequester(focusRequester)
                                .onFocusChanged { settingsSearchFocused = it.isFocused },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.search_settings_placeholder),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            singleLine = true,
                            shape = CircleShape,
                            leadingIcon = {
                                Icon(
                                    AppIcons.Filled.Search,
                                    contentDescription = stringResource(R.string.search_settings_icon_desc),
                                    tint = if (settingsSearchFocused) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                        Icon(
                                            AppIcons.Filled.Clear,
                                            contentDescription = stringResource(R.string.clear_search),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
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
                    } else {
                        Text(stringResource(R.string.settings))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            AppIcons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleSearch) {
                        Icon(
                            imageVector = if (uiState.isSearchActive) AppIcons.Filled.Clear else AppIcons.Filled.Search,
                            contentDescription = if (uiState.isSearchActive) stringResource(R.string.close_search) else stringResource(R.string.search_settings_icon_desc)
                        )
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { paddingValues ->
        // Not remembered: the content lambdas capture current setting
        // values, and a remembered list kept the first composition's
        // values, so rows could show stale state after a change.
        val settingSections = listOf(
                SettingSection(
                    titleRes = R.string.appearance_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.language_title, keywords = listOf("translation", "it", "en", "fr", "french", "français")) {
                            SettingSelector(
                                titleRes = R.string.language_title,
                                description = stringResource(R.string.language_desc),
                                options = AppLocale.entries,
                                selectedOption = currentLocale,
                                onOptionSelected = { viewModel.setAppLocale(it) },
                                getDisplayName = { getAppLocaleDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.theme_title, keywords = listOf("theme", "color", "colours", "palette", "classic", "current", "graphite", "ocean", "forest", "violet", "amber", "tema", "colore", "classico", "attuale", "grafite", "oceano", "foresta", "viola", "ambra", "thème", "couleur", "classique", "actuel", "graphite", "océan", "forêt", "violet", "ambre")) {
                            ColorThemePicker(
                                selected = colorTheme,
                                mode = currentTheme,
                                useDynamicColors = useDynamicColors && supportsDynamicColors,
                                accentColorKey = accentColorKey,
                                onSelected = { viewModel.setColorTheme(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.theme_mode_title, keywords = listOf("dark", "light", "amoled", "system", "brightness")) {
                            SettingSelector(
                                titleRes = R.string.theme_mode_title,
                                description = stringResource(getThemeDescriptionRes(currentTheme)),
                                options = AppTheme.entries,
                                selectedOption = currentTheme,
                                onOptionSelected = { viewModel.setTheme(it) },
                                getDisplayName = { getThemeDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.dynamic_colors_title, keywords = listOf("system theme", "material you")) {
                            val desc = if (supportsDynamicColors) stringResource(R.string.dynamic_colors_desc) else stringResource(R.string.dynamic_colors_req_android_12)
                            SettingSwitch(
                                titleRes = R.string.dynamic_colors_title,
                                description = desc,
                                checked = useDynamicColors && supportsDynamicColors,
                                onCheckedChange = { viewModel.setUseDynamicColors(it) },
                                enabled = supportsDynamicColors
                            )
                        },
                        SettingContent(
                            titleRes = R.string.accent_color_title,
                            keywords = listOf("customize colors"),
                            visible = colorTheme == AppColorTheme.CLASSIC &&
                                (!useDynamicColors || !supportsDynamicColors)
                        ) {
                            AccentColorSetting(
                                currentAccentKey = accentColorKey,
                                onClick = viewModel::showAccentColorDialog
                            )
                        },
                        SettingContent(titleRes = R.string.folder_name_position_title, keywords = listOf("above", "below", "hidden")) {
                            SettingSelector(
                                titleRes = R.string.folder_name_position_title,
                                description = stringResource(R.string.folder_name_position_desc),
                                options = FolderNameLayout.entries,
                                selectedOption = folderNameLayout,
                                onOptionSelected = { viewModel.setFolderNameLayout(it) },
                                getDisplayName = { getFolderNameLayoutDisplayName(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.compact_folder_view_title, keywords = listOf("list style")) {
                            SettingSwitch(
                                titleRes = R.string.compact_folder_view_title,
                                description = stringResource(R.string.compact_folder_view_desc),
                                checked = compactFolderView,
                                onCheckedChange = { viewModel.setCompactFolderView(it) })
                        },
                        SettingContent(titleRes = R.string.legacy_folder_icons_title, keywords = listOf("legacy", "letter icon")) {
                            SettingSwitch(
                                titleRes = R.string.legacy_folder_icons_title,
                                description = stringResource(R.string.legacy_folder_icons_desc),
                                checked = useLegacyFolderIcons,
                                onCheckedChange = { viewModel.setUseLegacyFolderIcons(it) })
                        },
                        SettingContent(titleRes = R.string.hide_media_filename_title, keywords = listOf("overlay")) {
                            SettingSwitch(
                                titleRes = R.string.hide_media_filename_title,
                                description = stringResource(R.string.hide_media_filename_desc),
                                checked = hideFilename,
                                onCheckedChange = { viewModel.setHideFilename(it) })
                        },
                        SettingContent(titleRes = R.string.folder_bar_layout_title, keywords = listOf("horizontal", "vertical", "scrolling")) {
                            SettingSelector(
                                titleRes = R.string.folder_bar_layout_title,
                                description = stringResource(R.string.folder_bar_layout_desc),
                                options = FolderBarLayout.entries,
                                selectedOption = folderBarLayout,
                                onOptionSelected = { viewModel.setFolderBarLayout(it) },
                                getDisplayName = { layout ->
                                    when (layout) {
                                        FolderBarLayout.HORIZONTAL -> stringResource(R.string.layout_horizontal)
                                        FolderBarLayout.VERTICAL -> stringResource(R.string.layout_vertical)
                                    }
                                })
                        },
                        SettingContent(titleRes = R.string.skip_partial_expansion_title, keywords = listOf("review changes sheet", "animation")) {
                            SettingSwitch(
                                titleRes = R.string.skip_partial_expansion_title,
                                description = stringResource(R.string.skip_partial_expansion_desc),
                                checked = skipPartialExpansion,
                                onCheckedChange = { viewModel.onSkipPartialExpansionChanged(it) })
                        },
                        SettingContent(titleRes = R.string.use_full_screen_summary_title, keywords = listOf("maximize", "height")) {
                            SettingSwitch(
                                titleRes = R.string.use_full_screen_summary_title,
                                description = stringResource(R.string.use_full_screen_summary_desc),
                                checked = useFullScreenSummarySheet,
                                onCheckedChange = { viewModel.onUseFullScreenSummarySheetChanged(it) })
                        }
                    )
                ),
                SettingSection(
                    titleRes = R.string.behavior_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.swipe_sensitivity_title, keywords = listOf("low", "medium", "high")) {
                            SettingSelector(
                                titleRes = R.string.swipe_sensitivity_title,
                                description = stringResource(R.string.swipe_sensitivity_desc),
                                options = SwipeSensitivity.entries,
                                selectedOption = swipeSensitivity,
                                onOptionSelected = { viewModel.setSwipeSensitivity(it) },
                                getDisplayName = { getSwipeSensitivityDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.swipe_down_action_title, keywords = listOf("gesture", "shortcut", "edit", "skip", "add folder", "share", "open")) {
                            SettingSelector(
                                titleRes = R.string.swipe_down_action_title,
                                description = stringResource(R.string.swipe_down_action_desc),
                                options = SwipeDownAction.entries,
                                selectedOption = swipeDownAction,
                                onOptionSelected = { viewModel.setSwipeDownAction(it) },
                                getDisplayName = { getSwipeDownActionDisplayName(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.full_screen_swipe_title, keywords = listOf("gesture area", "background")) {
                            SettingSwitch(
                                titleRes = R.string.full_screen_swipe_title,
                                description = stringResource(R.string.full_screen_swipe_desc),
                                checked = fullScreenSwipe,
                                onCheckedChange = { viewModel.setFullScreenSwipe(it) })
                        },
                        SettingContent(titleRes = R.string.default_video_speed_title, keywords = listOf("playback")) {
                            val videoSpeedOptions = listOf(1.0f, 1.5f, 2.0f)
                            SettingSelector(
                                titleRes = R.string.default_video_speed_title,
                                description = stringResource(R.string.default_video_speed_desc),
                                options = videoSpeedOptions,
                                selectedOption = defaultVideoSpeed,
                                onOptionSelected = { viewModel.setDefaultVideoSpeed(it) },
                                getDisplayName = { speed -> "${speed}x" }
                            )
                        },
                        SettingContent(titleRes = R.string.screenshot_deletes_video_title, keywords = listOf("screenshot also deletes original video")) {
                            SettingSwitch(
                                titleRes = R.string.screenshot_deletes_video_title,
                                description = stringResource(R.string.screenshot_deletes_video_desc),
                                checked = screenshotDeletesVideo,
                                onCheckedChange = { viewModel.setScreenshotDeletesVideo(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.screenshot_quality_title, keywords = listOf("jpeg")) {
                            val qualityOptions = listOf("95", "90", "85", "75")
                            SettingSelector(
                                titleRes = R.string.screenshot_quality_title,
                                description = stringResource(R.string.screenshot_quality_desc),
                                options = qualityOptions,
                                selectedOption = screenshotJpegQuality,
                                onOptionSelected = { viewModel.setScreenshotJpegQuality(it) },
                                getDisplayName = { quality ->
                                    when(quality) {
                                        "95" -> stringResource(R.string.quality_high)
                                        "90" -> stringResource(R.string.quality_good)
                                        "85" -> stringResource(R.string.quality_balanced)
                                        "75" -> stringResource(R.string.quality_low)
                                        else -> quality
                                    }
                                }
                            )
                        },
                        SettingContent(titleRes = R.string.folder_selection_mode_title, keywords = listOf("all", "remember", "none")) {
                            SettingSelector(
                                titleRes = R.string.folder_selection_mode_title,
                                description = stringResource(getFolderSelectionModeDescriptionRes(folderSelectionMode)),
                                options = FolderSelectionMode.entries,
                                selectedOption = folderSelectionMode,
                                onOptionSelected = { viewModel.setFolderSelectionMode(it) },
                                getDisplayName = { getFolderSelectionModeDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.show_favorites_setup_title, keywords = listOf("show favorites in setup")) {
                            SettingSwitch(
                                titleRes = R.string.show_favorites_setup_title,
                                description = stringResource(R.string.show_favorites_setup_desc),
                                checked = showFavoritesInSetup,
                                onCheckedChange = { viewModel.setShowFavoritesInSetup(it) })
                        },
                        SettingContent(titleRes = R.string.invert_swipe_title, keywords = listOf("left", "right", "keep", "delete")) {
                            SettingSwitch(
                                titleRes = R.string.invert_swipe_title,
                                description = stringResource(R.string.invert_swipe_desc),
                                checked = invertSwipe,
                                onCheckedChange = { viewModel.setInvertSwipe(it) })
                        },
                        SettingContent(titleRes = R.string.hide_skip_button_title, keywords = listOf("hide skip button")) {
                            SettingSwitch(
                                titleRes = R.string.hide_skip_button_title,
                                description = stringResource(R.string.hide_skip_button_desc),
                                checked = hideSkipButton,
                                onCheckedChange = { viewModel.setHideSkipButton(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.add_fav_by_default_title, keywords = listOf("target folder")) {
                            SettingSwitch(
                                titleRes = R.string.add_fav_by_default_title,
                                description = stringResource(R.string.add_fav_by_default_desc),
                                checked = addFavoriteToTargetByDefault,
                                onCheckedChange = { viewModel.setAddFavoriteToTargetByDefault(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.unfav_removes_from_bar_title, keywords = listOf("hide folder")) {
                            SettingSwitch(
                                titleRes = R.string.unfav_removes_from_bar_title,
                                description = stringResource(R.string.unfav_removes_from_bar_desc),
                                checked = unfavoriteRemovesFromBar,
                                onCheckedChange = { viewModel.setUnfavoriteRemovesFromBar(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.hint_on_existing_folder_title, keywords = listOf("hint on existing folder name")) {
                            SettingSwitch(
                                titleRes = R.string.hint_on_existing_folder_title,
                                description = stringResource(R.string.hint_on_existing_folder_desc),
                                checked = hintOnExistingFolderName,
                                onCheckedChange = { viewModel.setHintOnExistingFolderName(it) }
                            )
                        },
                        SettingContent(titleRes = R.string.initial_dialog_focus_title, keywords = listOf("search path", "folder name")) {
                            SettingSelector(
                                titleRes = R.string.initial_dialog_focus_title,
                                description = stringResource(R.string.initial_dialog_focus_desc),
                                options = AddFolderFocusTarget.entries,
                                selectedOption = addFolderFocusTarget,
                                onOptionSelected = { viewModel.setAddFolderFocusTarget(it) },
                                getDisplayName = { getAddFolderFocusTargetDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.default_album_location_title, keywords = listOf("pictures", "dcim", "movies", "custom folder")) {
                            DefaultAlbumLocationSetting(viewModel, defaultPath, pathOptions)
                        },
                        SettingContent(titleRes = R.string.remember_organized_media_title, keywords = listOf("remember organized media", "skip media", "reset history")) {
                            RememberMediaSetting(viewModel, rememberProcessedMedia)
                        },
                        SettingContent(titleRes = R.string.forget_sorted_media_folder_title, keywords = listOf("forget sorted media", "reappear")) {
                            ForgetSortedMediaSetting(viewModel)
                        },
                        SettingContent(titleRes = R.string.search_autofocus_title, keywords = listOf("search bar")) {
                            SettingSwitch(
                                titleRes = R.string.search_autofocus_title,
                                description = stringResource(R.string.search_autofocus_desc),
                                checked = searchAutofocusEnabled,
                                onCheckedChange = { viewModel.setSearchAutofocusEnabled(it) })
                        },
                        SettingContent(titleRes = R.string.unselect_all_behavior_title, keywords = listOf("global", "visible")) {
                            SettingSelector(
                                titleRes = R.string.unselect_all_behavior_title,
                                description = stringResource(getUnselectAllScopeDescriptionRes(unselectAllInSearchScope)),
                                options = UnselectScanScope.entries,
                                selectedOption = unselectAllInSearchScope,
                                onOptionSelected = { viewModel.setUnselectAllInSearchScope(it) },
                                getDisplayName = { getUnselectAllScopeDisplayName(it) })
                        }
                    )
                ),
                SettingSection(
                    titleRes = R.string.duplicate_finder_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.similarity_level_title, keywords = listOf("duplicates", "strict", "balanced", "loose")) {
                            SettingSelector(
                                titleRes = R.string.similarity_level_title,
                                description = stringResource(getSimilarityLevelDescriptionRes(similarityThresholdLevel)),
                                options = SimilarityThresholdLevel.entries,
                                selectedOption = similarityThresholdLevel,
                                onOptionSelected = { viewModel.setSimilarityThresholdLevel(it) },
                                getDisplayName = { getSimilarityLevelDisplayName(it) })
                        },
                        SettingContent(titleRes = R.string.scan_scope_title, keywords = listOf("whitelist", "blacklist")) {
                            SettingSelector(
                                titleRes = R.string.scan_scope_title,
                                description = getScanScopeDescription(duplicateScanScope, duplicateScanIncludeList, duplicateScanExcludeList),
                                options = DuplicateScanScope.entries,
                                selectedOption = duplicateScanScope,
                                onOptionSelected = { viewModel.setDuplicateScanScope(it) },
                                getDisplayName = { getScanScopeDisplayName(it) }
                            )
                        },
                        SettingContent(
                            titleRes = R.string.manage_include_list,
                            keywords = listOf("folders", "include", "exclude"),
                            visible = duplicateScanScope != DuplicateScanScope.ALL_FILES
                        ) {
                            val title = if (duplicateScanScope == DuplicateScanScope.INCLUDE_LIST) {
                                stringResource(R.string.manage_include_list)
                            } else {
                                stringResource(R.string.manage_exclude_list)
                            }
                            val listSize = if (duplicateScanScope == DuplicateScanScope.INCLUDE_LIST) {
                                duplicateScanIncludeList.size
                            } else {
                                duplicateScanExcludeList.size
                            }
                            SettingsItem(
                                title = stringResource(
                                    R.string.manage_list_format, title, listSize
                                ),
                                summary = "",
                                onClick = { viewModel.showDuplicateScanScopeDialog() }
                            )
                        }
                    )
                ),
                SettingSection(
                    titleRes = R.string.advanced_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.media_indexing_status_title, keywords = listOf("mediastore", "scan")) {
                            MediaIndexingStatusItem(
                                status = uiState.indexingStatus,
                                isStatusLoading = uiState.isIndexingStatusLoading,
                                isScanning = uiState.isIndexing,
                                onRefresh = viewModel::refreshIndexingStatus,
                                onScan = viewModel::triggerFullScan,
                                onViewFiles = viewModel::showUnindexedFilesDialog
                            )
                        },
                        SettingContent(titleRes = R.string.export_target_favorites_title, keywords = listOf("save", "backup")) {
                            SettingsItem(
                                title = stringResource(R.string.export_target_favorites_title),
                                summary = stringResource(R.string.export_target_favorites_desc),
                                onClick = { exportFavoritesLauncher.launch(defaultExportFilename) }
                            )
                        },
                        SettingContent(titleRes = R.string.import_target_favorites_title, keywords = listOf("load", "restore")) {
                            SettingsItem(
                                title = stringResource(R.string.import_target_favorites_title),
                                summary = stringResource(R.string.import_target_favorites_desc),
                                onClick = { importFavoritesLauncher.launch(arrayOf("application/json", "text/plain")) }
                            )
                        },
                        SettingContent(titleRes = R.string.reset_dialog_warnings_title, keywords = listOf("confirmation")) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable(role = Role.Button) { viewModel.resetDialogWarnings() }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.reset_dialog_warnings_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.reset_dialog_warnings_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = AppIcons.Filled.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    )
                ),
                SettingSection(
                    titleRes = R.string.help_support_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.onboarding_tutorial_title, keywords = listOf("replay", "help")) {
                            SettingsItem(
                                title = stringResource(R.string.onboarding_tutorial_title),
                                summary = stringResource(R.string.onboarding_tutorial_desc),
                                onClick = { viewModel.resetOnboarding() }
                            )
                        }
                    )
                ),
                SettingSection(
                    titleRes = R.string.about_section_title,
                    items = listOf(
                        SettingContent(titleRes = R.string.support_development_title, keywords = listOf("donate", "funding", "crypto", "bitcoin")) {
                            SettingsItem(
                                title = stringResource(R.string.support_development_title),
                                summary = stringResource(R.string.support_development_desc),
                                onClick = { showFundingDialog = true }
                            )
                        },
                        SettingContent(titleRes = R.string.version_title, keywords = listOf("build")) {
                            val versionString = viewModel.appVersion
                            val copyMessage = stringResource(R.string.app_version_copied, versionString)
                            SettingsItem(
                                title = stringResource(R.string.version_title),
                                summary = versionString,
                                onLongClick = {
                                    scope.launch {
                                        val clipData = ClipData.newPlainText("label", versionString)
                                        val clipEntry = ClipEntry(clipData)
                                        clipboard.setClipEntry(clipEntry)
                                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                                            android.widget.Toast.makeText(context, copyMessage, android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                        },
                        SettingContent(titleRes = R.string.about_cleansweep_title, keywords = listOf("info")) {
                            SettingsItem(
                                title = stringResource(R.string.about_cleansweep_title),
                                summary = stringResource(R.string.about_cleansweep_desc),
                                onClick = { showAboutSortMediaDialog = true }
                            )
                        },
                        SettingContent(titleRes = R.string.github_summary, keywords = listOf("source code")) {
                            val uriHandler = LocalUriHandler.current
                            val url = stringResource(R.string.github_summary)
                            SettingsItem(
                                title = stringResource(R.string.github_title),
                                summary = url,
                                onClick = { uriHandler.openUri("https://$url") }
                            )
                        },
                        SettingContent(titleRes = R.string.gitlab_summary, keywords = listOf("mirror")) {
                            val uriHandler = LocalUriHandler.current
                            // Removing "(read-only mirror)" suffix for URL
                            val url = stringResource(R.string.gitlab_summary).substringBefore(" ")
                            SettingsItem(
                                title = stringResource(R.string.gitlab_title),
                                summary = stringResource(R.string.gitlab_summary),
                                onClick = { uriHandler.openUri("https://$url") }
                            )
                        },
                        SettingContent(titleRes = R.string.credits_title, keywords = listOf("credits", "maintainer", "author", "license", "gpl")) {
                            CreditsSection()
                        },
                        SettingContent(titleRes = R.string.open_source_licenses_title, keywords = listOf("libraries")) {
                            SettingsItem(
                                title = stringResource(R.string.open_source_licenses_title),
                                summary = stringResource(R.string.open_source_licenses_desc),
                                onClick = onNavigateToLibraries
                            )
                        }
                    )
                )
        )

        val resources = LocalResources.current
        val visibleSections = settingSections.mapNotNull { section ->
            val visibleItems = section.items.filter { it.visible }
            if (visibleItems.isEmpty()) null else section.copy(items = visibleItems)
        }
        val filteredSections = run {
            if (debouncedSearchQuery.isBlank()) {
                visibleSections
            } else {
                visibleSections.mapNotNull { section ->
                    val sectionTitle = resources.getString(section.titleRes)
                    val sectionTitleMatches = sectionTitle.contains(debouncedSearchQuery, ignoreCase = true)
                    val matchingItems = section.items.filter { item ->
                        val itemTitle = resources.getString(item.titleRes)
                        itemTitle.contains(debouncedSearchQuery, ignoreCase = true) ||
                                item.keywords.any { it.contains(debouncedSearchQuery, ignoreCase = true) }
                    }
                    if (sectionTitleMatches || matchingItems.isNotEmpty()) {
                        section.copy(items = if (sectionTitleMatches) section.items else matchingItems)
                    } else {
                        null
                    }
                }
            }
        }

        // LazyColumn per setting: composing all ~47 settings (and the
        // theme picker) on open was wasteful, and search keys keep item
        // identity. Visually each section is one grouped surface from the
        // approved proposal: header, then compact rows separated by
        // dividers. The surface is drawn per item (rounded only on the
        // first/last row) so laziness is preserved.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(
                start = 16.dp, top = 8.dp, end = 16.dp,
                bottom = if (isGestureMode) 16.dp else 48.dp
            )
        ) {
            filteredSections.forEachIndexed { index, section ->
                item(key = "section_${section.titleRes}") {
                    Column {
                        if (index > 0) {
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                        Text(
                            text = stringResource(section.titleRes).uppercase(appLocale),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        )
                    }
                }
                items(
                    section.items,
                    key = { item -> "setting_${section.titleRes}_${item.titleRes}" }
                ) { item ->
                    val isFirst = item === section.items.firstOrNull()
                    val isLast = item === section.items.lastOrNull()
                    val groupShape = when {
                        isFirst && isLast -> SettingsGroupShapeSingle
                        isFirst -> SettingsGroupShapeFirst
                        isLast -> SettingsGroupShapeLast
                        else -> SettingsGroupShapeMiddle
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(groupShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 16.dp)
                    ) {
                        item.content()
                        if (!isLast) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                                    .copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }

            if (filteredSections.isEmpty() && debouncedSearchQuery.isNotBlank()) {
                item(key = "no_results") {
                    Text(
                        text = stringResource(R.string.no_settings_found, debouncedSearchQuery),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showFundingDialog) {
        FundingDialog(onDismiss = { showFundingDialog = false })
    }

    if (uiState.showUnindexedFilesDialog) {
        UnindexedFilesDialog(
            filePaths = displayedUnindexedFiles,
            totalUnindexedCount = uiState.unindexedFilePaths.size,
            showHidden = uiState.showHiddenUnindexedFiles,
            onToggleShowHidden = viewModel::toggleShowHiddenUnindexedFiles,
            onDismiss = viewModel::dismissUnindexedFilesDialog
        )
    }

    if (uiState.showAccentColorDialog) {
        AccentColorDialog(
            currentAccentKey = accentColorKey,
            onDismiss = viewModel::dismissAccentColorDialog,
            onColorSelected = viewModel::setAccentColor
        )
    }

    if (showAboutSortMediaDialog) {
        AppDialog(
            onDismissRequest = { showAboutSortMediaDialog = false },
            title = { Text(stringResource(R.string.about_cleansweep_title), style = MaterialTheme.typography.headlineSmall) },
            text = { Text(stringResource(R.string.version_title) + ": ${viewModel.appVersion}", style = MaterialTheme.typography.bodyLarge) },
            buttons = {
                TextButton(onClick = { showAboutSortMediaDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (uiState.showDuplicateScanScopeDialog) {
        val title = if (duplicateScanScope == DuplicateScanScope.INCLUDE_LIST) stringResource(R.string.manage_include_list) else stringResource(R.string.manage_exclude_list)
        val folderList = if (duplicateScanScope == DuplicateScanScope.INCLUDE_LIST) duplicateScanIncludeList else duplicateScanExcludeList
        val isForInclude = duplicateScanScope == DuplicateScanScope.INCLUDE_LIST

        DuplicateScanScopeManagementDialog(
            title = title,
            folderList = folderList.toList(),
            onDismiss = viewModel::dismissDuplicateScanScopeDialog,
            onAddFolder = { viewModel.showDuplicateScanScopeFolderSearch(isForInclude) },
            onRemoveFolder = viewModel::removeFolderFromScanScopeList
        )
    }

    if (uiState.showDuplicateScanScopeFolderSearch) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.add_folder),
            searchLabel = stringResource(R.string.search_hint) + "…",
            confirmButtonText = stringResource(R.string.confirm),
            autoConfirmOnSelection = false,
            onDismiss = viewModel::dismissFolderSearchDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = viewModel::onPathSelected,
            onConfirm = {
                val selectedPath = folderSearchState.browsePath
                if (selectedPath != null) {
                    viewModel.addFolderToScanScopeList(selectedPath)
                }
            },
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    val missingFolders = uiState.missingImportedFolders
    if (missingFolders != null) {
        AppDialog(
            onDismissRequest = { viewModel.dismissMissingFoldersDialog() },
            title = { Text(stringResource(R.string.some_folders_not_found_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.some_folders_not_found_body))
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(modifier = Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                        missingFolders.forEach { path ->
                            Text(".../${path.takeLast(35)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissMissingFoldersDialog() }) {
                    Text(stringResource(R.string.skip))
                }
                Button(onClick = { viewModel.createAndImportMissingFolders() }) {
                    Text(stringResource(R.string.create))
                }
            }
        )
    }

    if (uiState.showDefaultPathSearchDialog) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.default_album_location_title),
            searchLabel = stringResource(R.string.search_hint) + "…",
            confirmButtonText = stringResource(R.string.confirm),
            autoConfirmOnSelection = false,
            onDismiss = viewModel::dismissFolderSearchDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = viewModel::onPathSelected,
            onConfirm = viewModel::confirmDefaultPathSelection,
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    if (uiState.showForgetMediaSearchDialog) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.forget_sorted_media_title),
            searchLabel = stringResource(R.string.search_hint) + "…",
            confirmButtonText = stringResource(R.string.forget_action),
            autoConfirmOnSelection = true,
            onDismiss = viewModel::dismissFolderSearchDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = { path -> viewModel.forgetSortedMediaInFolder(path) },
            onConfirm = { /* Not needed here */ },
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    if (uiState.showConfirmForgetFolderDialog) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("forgetFolder") },
            title = { Text(stringResource(R.string.forget_confirm_title)) },
            text = { Text(stringResource(R.string.forget_confirm_body, File(uiState.folderToForget ?: "").name)) },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("forgetFolder") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmForgetSortedMediaInFolder) { Text(stringResource(R.string.confirm)) }
            }
        )
    }

    if (uiState.showResetDialogsConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetWarnings") },
            title = { Text(stringResource(R.string.reset_all_warnings_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_all_warnings_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetWarnings") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmResetDialogWarnings) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetHistoryConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetHistory") },
            title = { Text(stringResource(R.string.reset_history_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_history_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetHistory") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmResetHistory) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetSourceFavoritesConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetSource") },
            title = { Text(stringResource(R.string.reset_source_favs_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_source_favs_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetSource") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmClearSourceFavorites) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetTargetFavoritesConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetTarget") },
            title = { Text(stringResource(R.string.reset_target_favs_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_target_favs_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetTarget") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmClearTargetFavorites) { Text(stringResource(R.string.reset)) }
            }
        )
    }
}

private fun formatPathForDisplay(path: String): Pair<String, String> {
    val file = File(path)
    val name = file.name
    val parentPath = file.parent?.replace("/storage/emulated/0", "") ?: ""
    val displayParent = if (parentPath.length > 30) "...${parentPath.takeLast(27)}" else parentPath
    return Pair(name, displayParent)
}

@Composable
private fun DuplicateScanScopeManagementDialog(
    title: String,
    folderList: List<String>,
    onDismiss: () -> Unit,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (folderList.isEmpty()) {
                Text(stringResource(R.string.no_folders_added_to_list))
            } else {
                LazyColumn(modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 350.dp)) {
                    items(folderList) { path ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Icon(AppIcons.Filled.Folder, contentDescription = null, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = ".../${path.takeLast(35)}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onRemoveFolder(path) }) {
                                Icon(AppIcons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    }
                }
            }
        },
        buttons = {
            OutlinedButton(onClick = onAddFolder) {
                Icon(AppIcons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.add_folder))
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun UnindexedFilesDialog(
    filePaths: List<String>,
    totalUnindexedCount: Int,
    showHidden: Boolean,
    onToggleShowHidden: () -> Unit,
    onDismiss: () -> Unit
) {
    val groupedFiles = remember(filePaths) {
        filePaths.groupBy { File(it).parent ?: "Unknown Location" }
    }
    val unknownLocation = stringResource(R.string.unknown_location)

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.unindexed_files_dialog_title)) },
        text = {
            Column {
                if (filePaths.isEmpty() && totalUnindexedCount > 0) {
                    Text(
                        text = stringResource(R.string.unindexed_files_ideal_state),
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else if (filePaths.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_unindexed_files_found),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (filePaths.isNotEmpty()) {
                    LazyColumn(modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .heightIn(max = 350.dp)) {
                        item {
                            val descriptionText = if (showHidden) {
                                stringResource(R.string.unindexed_files_system_desc)
                            } else {
                                stringResource(R.string.unindexed_files_user_desc)
                            }
                            Text(
                                text = descriptionText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        groupedFiles.forEach { (directory, files) ->
                            val dirName = if (directory == "Unknown Location") unknownLocation else directory
                            item {
                                Text(
                                    text = dirName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                )
                                HorizontalDivider()
                            }
                            items(files) { filePath ->
                                val file = File(filePath)
                                val formattedPath = "${file.parentFile?.name ?: "..."}/${file.name}"
                                Text(
                                    text = formattedPath,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = showHidden, role = androidx.compose.ui.semantics.Role.Checkbox) { onToggleShowHidden() }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = showHidden, onCheckedChange = null)
                    Text(stringResource(R.string.show_hidden_temp_files))
                }
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun MediaIndexingStatusItem(
    status: DetailedIndexingStatus?,
    isStatusLoading: Boolean,
    isScanning: Boolean,
    onRefresh: () -> Unit,
    onScan: () -> Unit,
    onViewFiles: () -> Unit
) {
    val statusText = when {
        isScanning -> stringResource(R.string.indexing_status_scanning)
        isStatusLoading -> stringResource(R.string.indexing_status_loading)
        status == null -> stringResource(R.string.indexing_status_initial)
        else -> {
            val percentage = if (status.total > 0) (status.indexed.toDouble() / status.total * 100) else 100.0
            val formattedPercentage = Formatters.percent(percentage)
            val totalFormatted = Formatters.count(status.total.toLong())
            val indexedFormatted = Formatters.count(status.indexed.toLong())
            stringResource(R.string.indexing_status_format, indexedFormatted, totalFormatted, formattedPercentage)
        }
    }

    val supportingText = if (status != null && !isScanning && !isStatusLoading) {
        if (status.total > status.indexed) {
            val unindexedTotal = status.unindexedUserFiles + status.unindexedHiddenFiles
            val breakdown = stringResource(R.string.indexing_status_breakdown, status.unindexedUserFiles, status.unindexedHiddenFiles)
            pluralStringResource(R.plurals.indexing_status_unindexed_count, unindexedTotal, unindexedTotal) + "\n$breakdown"
        } else {
            stringResource(R.string.indexing_status_all_indexed)
        }
    } else null

    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = {
            Text(
                text = stringResource(R.string.media_indexing_status_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        supportingContent = {
            Column {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (supportingText != null) {
                    val hasUnindexedFiles = status != null && status.total > status.indexed
                    val clickableModifier = if (hasUnindexedFiles) {
                        Modifier.clickable(role = Role.Button) { onViewFiles() }.heightIn(min = 48.dp).padding(vertical = 6.dp)
                    } else {
                        Modifier
                    }
                    val textColor = if(hasUnindexedFiles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

                    Spacer(Modifier.height(4.dp))
                    Text(
                        supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor,
                        modifier = clickableModifier
                    )
                }
            }
        },
        leadingContent = {
            if (isStatusLoading || isScanning) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                Icon(AppIcons.Filled.Info, contentDescription = null)
            }
        },
        trailingContent = {
            IconButton(
                onClick = {
                    if (status != null && status.total > status.indexed) {
                        onScan()
                    } else {
                        onRefresh()
                    }
                },
                enabled = !isScanning && !isStatusLoading
            ) {
                Icon(AppIcons.Filled.Refresh, contentDescription = stringResource(R.string.refresh_scan_icon_desc))
            }
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}

/**
 * Color theme picker: one preview card per palette, drawn with that
 * palette's own scheme for the current brightness mode (mini home card +
 * Delete/Keep dots, so the decision colors are visible before choosing).
 * Selection is marked with border, check and radio semantics, never by
 * color alone.
 */
@Composable
private fun ColorThemePicker(
    selected: AppColorTheme,
    mode: AppTheme,
    useDynamicColors: Boolean,
    accentColorKey: String,
    onSelected: (AppColorTheme) -> Unit
) {
    val dark = mode.isDark
    val context = LocalContext.current
    // Effective accents exactly as CleanSweepTheme applies them: dynamic
    // hybrid when on, accent override for CLASSIC when off.
    val dynamicScheme = remember(dark, useDynamicColors) {
        if (!useDynamicColors) null
        else if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    val accent = remember(accentColorKey) {
        predefinedAccentColors.find { it.key == accentColorKey } ?: predefinedAccentColors.first()
    }
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Text(text = stringResource(R.string.theme_title), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.theme_palette_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppColorTheme.entries.chunked(2).forEach { rowThemes ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowThemes.forEach { palette ->
                        ColorThemePreviewCard(
                            palette = palette,
                            mode = mode,
                            dark = dark,
                            dynamicScheme = dynamicScheme,
                            accentPrimary = if (palette == AppColorTheme.CLASSIC && dynamicScheme == null) {
                                if (dark) accent.darkColor to Color(0xFF003258)
                                else accent.lightColor to Color.White
                            } else null,
                            selected = palette == selected,
                            onClick = { onSelected(palette) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowThemes.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(getColorThemeDescriptionRes(selected)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ColorThemePreviewCard(
    palette: AppColorTheme,
    mode: AppTheme,
    dark: Boolean,
    dynamicScheme: ColorScheme?,
    accentPrimary: Pair<Color, Color>?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = remember(palette, mode, dark, dynamicScheme, accentPrimary) {
        val base = colorThemeScheme(palette, mode, dark)
        when {
            dynamicScheme != null -> base.withDynamicAccents(dynamicScheme)
            accentPrimary != null -> base.copy(
                primary = accentPrimary.first, onPrimary = accentPrimary.second
            )
            else -> base
        }
    }
    val name = getColorThemeDisplayName(palette)
    val borderColor = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = name
                this.selected = selected
            }
            .padding(8.dp)
    ) {
        // Mini preview in the palette's own colors.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.background)
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerLow)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(scheme.onSurface)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(scheme.onSurfaceVariant)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(width = 26.dp, height = 12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.error)
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 26.dp, height = 12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.primary)
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 18.dp, height = 12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.secondaryContainer)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = AppIcons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AccentColorSetting(
    currentAccentKey: String,
    onClick: () -> Unit
) {
    val currentAccent = predefinedAccentColors.find { it.key == currentAccentKey }
        ?: predefinedAccentColors.first()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.accent_color_title), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = currentAccent.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = AppIcons.AutoMirrored.Filled.ArrowForwardIos,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AccentColorDialog(
    currentAccentKey: String,
    onDismiss: () -> Unit,
    onColorSelected: (String) -> Unit
) {
    var localSelectedKey by remember { mutableStateOf(currentAccentKey) }
    val isDark = isSystemInDarkTheme()

    val selectedAccent = predefinedAccentColors.find { it.key == localSelectedKey }
        ?: predefinedAccentColors.first()

    fun Color.toHexString(): String {
        return String.format("#%06X", (0xFFFFFF and this.toArgb()))
    }

    val selectedColorForHex = if (isDark) selectedAccent.darkColor else selectedAccent.lightColor

    val accentPickerDesc = stringResource(R.string.a11y_accent_color_picker)
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.customize_colors_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            val gradientColors = remember(isDark) {
                predefinedAccentColors.map { if (isDark) it.darkColor else it.lightColor }
            }

            Column {
                androidx.compose.foundation.Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .semantics {
                            contentDescription = accentPickerDesc
                            stateDescription = selectedAccent.displayName
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                                val index = (fraction * (gradientColors.size - 1)).roundToInt()
                                localSelectedKey = predefinedAccentColors[index].key
                            }
                        }
                ) {
                    drawRoundRect(
                        brush = Brush.linearGradient(colors = gradientColors),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx())
                    )

                    val selectedIndex = predefinedAccentColors.indexOfFirst { it.key == localSelectedKey }
                    if (selectedIndex != -1) {
                        val positionFraction = selectedIndex.toFloat() / (gradientColors.size - 1).toFloat()
                        val indicatorX = (size.width * positionFraction).coerceIn(12.dp.toPx(), size.width - 12.dp.toPx())

                        drawCircle(
                            color = Color.White,
                            radius = 12.dp.toPx(),
                            center = Offset(indicatorX, size.height / 2)
                        )
                        drawCircle(
                            color = gradientColors[selectedIndex],
                            radius = 8.dp.toPx(),
                            center = Offset(indicatorX, size.height / 2)
                        )
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.2f),
                            radius = 12.dp.toPx(),
                            center = Offset(indicatorX, size.height / 2),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = selectedColorForHex.toHexString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = { onColorSelected(localSelectedKey) }) {
                Text(stringResource(R.string.ok))
            }
        }
    )
}

/**
 * The one selector pattern for every choice setting (language, theme,
 * sensitivity, ...): compact proposal row with title/description on the
 * left and the current value plus chevron on the right. Tapping opens a
 * menu marking the current value with a check and emphasis, not colour
 * alone. Descriptions stay visible under the title (they carry meaning,
 * e.g. safety-related choices) but no longer get a full-width field.
 */
@Composable
private fun <T> SettingSelector(
    titleRes: Int,
    description: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    getDisplayName: @Composable (T) -> String
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = getDisplayName(selectedOption)
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    stateDescription = selectedName
                }
                .clickable(role = Role.Button) { expanded = true }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
                if (description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = selectedName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                // Two lines: long IT/FR values must stay readable
                // without opening the menu.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = 180.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = AppIcons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 220.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                DropdownMenuItem(
                    text = {
                        Text(
                            text = getDisplayName(option),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onOptionSelected(option)
                        expanded = false
                    },
                    leadingIcon = {
                        if (isSelected) {
                            Icon(AppIcons.Filled.Check, contentDescription = null)
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    titleRes: Int,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch) { onCheckedChange(it) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun DefaultAlbumLocationSetting(
    viewModel: SettingsViewModel,
    defaultPath: String,
    pathOptions: List<Pair<String, String>>
) {
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Text(text = stringResource(R.string.default_album_location_title), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.default_album_location_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            pathOptions.forEach { (name, path) ->
                FilterChip(
                    selected = defaultPath == path,
                    onClick = { viewModel.onDefaultAlbumPathChanged(path) },
                    label = {
                        Text(
                            text = name,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.showDefaultPathSearchDialog() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Icon(AppIcons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.search_custom_folder))
        }
        Spacer(modifier = Modifier.height(8.dp))
        val currentPathDisplay = if (defaultPath.isNotBlank()) {
            val standardOption = pathOptions.find { it.second == defaultPath }
            if (standardOption != null) stringResource(R.string.current_path_prefix, standardOption.first) else stringResource(R.string.current_path_prefix, ".../${defaultPath.takeLast(30)}")
        } else stringResource(R.string.no_default_folder_selected)
        Text(
            text = currentPathDisplay,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RememberMediaSetting(viewModel: SettingsViewModel, rememberProcessedMedia: Boolean) {
    Column {
        SettingSwitch(
            titleRes = R.string.remember_organized_media_title,
            description = stringResource(R.string.remember_organized_media_desc),
            checked = rememberProcessedMedia,
            onCheckedChange = { viewModel.setRememberProcessedMedia(it) }
        )
        AnimatedVisibility(visible = rememberProcessedMedia) {
            OutlinedButton(
                onClick = { viewModel.resetProcessedMediaIds() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(top = 4.dp, bottom = 12.dp)
            ) {
                Text(stringResource(R.string.reset_organized_media_history))
            }
        }
    }
}

@Composable
private fun ForgetSortedMediaSetting(viewModel: SettingsViewModel) {
    SettingsItem(
        title = stringResource(R.string.forget_sorted_media_folder_title),
        summary = stringResource(R.string.forget_sorted_media_folder_desc),
        onClick = { viewModel.showForgetMediaSearchDialog() }
    )
}

@Composable
private fun getAppLocaleDisplayName(locale: AppLocale): String {
    return when (locale) {
        AppLocale.SYSTEM -> stringResource(R.string.language_system)
        AppLocale.ENGLISH -> stringResource(R.string.language_english)
        AppLocale.ITALIAN -> stringResource(R.string.language_italian)
        AppLocale.FRENCH -> stringResource(R.string.language_french)
    }
}

@Composable
private fun getSwipeSensitivityDisplayName(sensitivity: SwipeSensitivity): String {
    return when (sensitivity) {
        SwipeSensitivity.LOW -> stringResource(R.string.sensitivity_low)
        SwipeSensitivity.MEDIUM -> stringResource(R.string.sensitivity_medium)
        SwipeSensitivity.HIGH -> stringResource(R.string.sensitivity_high)
    }
}

@Composable
private fun getSwipeDownActionDisplayName(action: SwipeDownAction): String {
    return when (action) {
        SwipeDownAction.NONE -> stringResource(R.string.action_none)
        SwipeDownAction.MOVE_TO_EDIT -> stringResource(R.string.move_to_to_edit)
        SwipeDownAction.SKIP_ITEM -> stringResource(R.string.skip_item)
        SwipeDownAction.ADD_TARGET_FOLDER -> stringResource(R.string.add_target_folder)
        SwipeDownAction.SHARE -> stringResource(R.string.share)
        SwipeDownAction.OPEN_WITH -> stringResource(R.string.open_with)
    }
}

@Composable
private fun getSimilarityLevelDisplayName(level: SimilarityThresholdLevel): String {
    return when (level) {
        SimilarityThresholdLevel.STRICT -> stringResource(R.string.similarity_level_strict)
        SimilarityThresholdLevel.BALANCED -> stringResource(R.string.similarity_level_balanced)
        SimilarityThresholdLevel.LOOSE -> stringResource(R.string.similarity_level_loose)
    }
}

@Composable
private fun getSimilarityLevelDescriptionRes(level: SimilarityThresholdLevel): Int {
    return when (level) {
        SimilarityThresholdLevel.STRICT -> R.string.similarity_level_strict_desc
        SimilarityThresholdLevel.BALANCED -> R.string.similarity_level_balanced_desc
        SimilarityThresholdLevel.LOOSE -> R.string.similarity_level_loose_desc
    }
}

@Composable
private fun getScanScopeDisplayName(scope: DuplicateScanScope): String {
    return when (scope) {
        DuplicateScanScope.ALL_FILES -> stringResource(R.string.scan_scope_all)
        DuplicateScanScope.INCLUDE_LIST -> stringResource(R.string.scan_scope_include)
        DuplicateScanScope.EXCLUDE_LIST -> stringResource(R.string.scan_scope_exclude)
    }
}

@Composable
private fun getScanScopeDescription(
    scope: DuplicateScanScope,
    includeList: Set<String>,
    excludeList: Set<String>
): String {
    return when (scope) {
        DuplicateScanScope.ALL_FILES -> stringResource(R.string.scan_scope_all_desc)
        DuplicateScanScope.INCLUDE_LIST -> pluralStringResource(R.plurals.scan_scope_include_desc, includeList.size, includeList.size)
        DuplicateScanScope.EXCLUDE_LIST -> pluralStringResource(R.plurals.scan_scope_exclude_desc, excludeList.size, excludeList.size)
    }
}

@Composable
private fun getFolderNameLayoutDisplayName(layout: FolderNameLayout): String {
    return when (layout) {
        FolderNameLayout.ABOVE -> stringResource(R.string.folder_name_layout_above)
        FolderNameLayout.BELOW -> stringResource(R.string.folder_name_layout_below)
        FolderNameLayout.HIDDEN -> stringResource(R.string.folder_name_layout_hidden)
    }
}

@Composable
private fun getColorThemeDisplayName(palette: AppColorTheme): String {
    return when (palette) {
        AppColorTheme.CLASSIC -> stringResource(R.string.theme_palette_classic)
        AppColorTheme.CURRENT -> stringResource(R.string.theme_palette_current)
        AppColorTheme.GRAPHITE_TEAL -> stringResource(R.string.theme_palette_graphite_teal)
        AppColorTheme.OCEAN -> stringResource(R.string.theme_palette_ocean)
        AppColorTheme.FOREST -> stringResource(R.string.theme_palette_forest)
        AppColorTheme.NIGHT_VIOLET -> stringResource(R.string.theme_palette_night_violet)
        AppColorTheme.WARM_AMBER -> stringResource(R.string.theme_palette_warm_amber)
    }
}

private fun getColorThemeDescriptionRes(palette: AppColorTheme): Int {
    return when (palette) {
        AppColorTheme.CLASSIC -> R.string.theme_palette_classic_desc
        AppColorTheme.CURRENT -> R.string.theme_palette_current_desc
        AppColorTheme.GRAPHITE_TEAL -> R.string.theme_palette_graphite_teal_desc
        AppColorTheme.OCEAN -> R.string.theme_palette_ocean_desc
        AppColorTheme.FOREST -> R.string.theme_palette_forest_desc
        AppColorTheme.NIGHT_VIOLET -> R.string.theme_palette_night_violet_desc
        AppColorTheme.WARM_AMBER -> R.string.theme_palette_warm_amber_desc
    }
}

@Composable
private fun getThemeDisplayName(theme: AppTheme): String {
    return when (theme) {
        AppTheme.SYSTEM -> stringResource(R.string.theme_system_display)
        AppTheme.LIGHT -> stringResource(R.string.theme_light_display)
        AppTheme.DARK -> stringResource(R.string.theme_dark_display)
        AppTheme.DARKER -> stringResource(R.string.theme_darker_display)
        AppTheme.AMOLED -> stringResource(R.string.theme_amoled_display)
    }
}

@Composable
private fun getThemeDescriptionRes(theme: AppTheme): Int {
    return when (theme) {
        AppTheme.SYSTEM -> R.string.theme_system_desc
        AppTheme.LIGHT -> R.string.theme_light_desc
        AppTheme.DARK -> R.string.theme_dark_desc
        AppTheme.DARKER -> R.string.theme_darker_desc
        AppTheme.AMOLED -> R.string.theme_amoled_desc
    }
}

@Composable
private fun getFolderSelectionModeDisplayName(mode: FolderSelectionMode): String {
    return when (mode) {
        FolderSelectionMode.ALL -> stringResource(R.string.mode_all_folders)
        FolderSelectionMode.REMEMBER -> stringResource(R.string.mode_remember_previous)
        FolderSelectionMode.NONE -> stringResource(R.string.mode_none)
    }
}

@Composable
private fun getFolderSelectionModeDescriptionRes(mode: FolderSelectionMode): Int {
    return when (mode) {
        FolderSelectionMode.ALL -> R.string.desc_mode_all
        FolderSelectionMode.REMEMBER -> R.string.desc_mode_remember
        FolderSelectionMode.NONE -> R.string.desc_mode_none
    }
}

@Composable
private fun getAddFolderFocusTargetDisplayName(target: AddFolderFocusTarget): String {
    return when (target) {
        AddFolderFocusTarget.SEARCH_PATH -> stringResource(R.string.focus_search_path)
        AddFolderFocusTarget.FOLDER_NAME -> stringResource(R.string.focus_folder_name)
        AddFolderFocusTarget.NONE -> stringResource(R.string.action_none)
    }
}

@Composable
private fun getUnselectAllScopeDisplayName(scope: UnselectScanScope): String {
    return when (scope) {
        UnselectScanScope.GLOBAL -> stringResource(R.string.unselect_everything)
        UnselectScanScope.VISIBLE_ONLY -> stringResource(R.string.unselect_visible_only)
    }
}

@Composable
private fun getUnselectAllScopeDescriptionRes(scope: UnselectScanScope): Int {
    return when (scope) {
        UnselectScanScope.GLOBAL -> R.string.desc_unselect_global
        UnselectScanScope.VISIBLE_ONLY -> R.string.desc_unselect_visible
    }
}

@Composable
private fun FundingDialog(onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    data class CryptoOption(val name: String, val network: String, val address: String)

    val options = remember {
        listOf(
            CryptoOption("Bitcoin", "BTC", "bc1qmzse7fuatzjws5a0n4evm9pjnj9sqmy0y6epu6"),
            CryptoOption("Ethereum", "ETH (ERC20)", "0xb4e7a72a06b606fecb1deb965573da07fcd86107"),
            CryptoOption("Solana", "SOL", "4sXJt424WjL3zcazC7mAccZAzeEpNreg2cpQQ8r7wMWr"),
            CryptoOption("BNB", "BSC (BEP20)", "0xb4e7a72a06b606fecb1deb965573da07fcd86107"),
            CryptoOption("USDT", "ETH/BSC", "0xb4e7a72a06b606fecb1deb965573da07fcd86107"),
            CryptoOption("XRP", "Ripple", "rp6jyrwvSrkKghyqXznZZuqM9TedrKiKEb"),
            CryptoOption("Litecoin", "LTC", "ltc1q8ey9y66frmlqg800m266vucjjux2672f6v2ffl"),
            CryptoOption("Tron", "TRC20", "TFSu7BfSjaiV1CioQgLaVAJsmNtPq4Cv1J"),
            CryptoOption("Monero", "XMR", "42Bh2WEy8LG6D4US4wCJ9aRKtuaKWgUM3Y35xBeCDgmvhWYhoJG9MbPPkW7o3GAGF1MNskK3jwXcGjByFDNrugZhEkqBrMT")
        )
    }

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.funding_dialog_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.funding_dialog_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    items(options) { option ->
                        val copyMsg = stringResource(R.string.address_copied)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    scope.launch {
                                        val clipData = ClipData.newPlainText("label", option.address)
                                        val clipEntry = ClipEntry(clipData)
                                        clipboard.setClipEntry(clipEntry)
                                        android.widget.Toast.makeText(context, copyMsg, android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = option.name, style = MaterialTheme.typography.titleSmall)
                                Text(text = option.network, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(text = option.address, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(AppIcons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy_address_icon_desc), tint = MaterialTheme.colorScheme.primary)
                        }
                        HorizontalDivider()
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.funding_dialog_footer),
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                )
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}
