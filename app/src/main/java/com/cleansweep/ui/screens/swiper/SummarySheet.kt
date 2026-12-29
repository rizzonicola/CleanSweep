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

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cleansweep.R
import com.cleansweep.data.repository.SummaryViewMode
import com.cleansweep.ui.components.FastScrollbar
import com.cleansweep.ui.components.SheetItemCard
import com.cleansweep.util.Formatters
import com.cleansweep.util.rememberIsUsingGestureNavigation
import kotlin.math.ceil

/** Items currently selected for deletion, one entry per file. */
private fun selectedDeleteChanges(toDelete: List<PendingChange>): List<PendingChange> =
    toDelete.distinctBy { it.item.id }

/**
 * Deletions that would actually be permanent if the user picks that mode:
 * plain deletes only. Screenshot-conversion originals (Screenshot /
 * ScreenshotAndDelete) always go to the trash, mirroring applyChanges.
 */
private fun permanentEligibleChanges(
    pendingChanges: List<PendingChange>,
    toDelete: List<PendingChange>
): List<PendingChange> {
    val conversionItemIds = pendingChanges
        .filter {
            it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
        }
        .map { it.item.id }
        .toSet()
    return toDelete
        .filter { it.action is SwiperAction.Delete && it.item.id !in conversionItemIds }
        .distinctBy { it.item.id }
}

/**
 * Review sheet. [onConfirm] receives whether deletions are permanent:
 * false (the default choice) moves them to the trash, true deletes them
 * permanently and is only delivered after an explicit confirmation dialog
 * naming how many items will be permanently deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummarySheet(
    pendingChanges: List<PendingChange>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    isApplyingChanges: Boolean,
    folderIdNameMap: Map<String, String>,
    onDismiss: () -> Unit,
    onConfirm: (permanentDelete: Boolean) -> Unit,
    onResetChanges: () -> Unit,
    onRevertChange: (PendingChange) -> Unit,
    viewMode: SummaryViewMode = SummaryViewMode.LIST,
    onToggleViewMode: () -> Unit = {},
    applyChangesButtonLabel: String = stringResource(R.string.apply_changes_button),
    cancelChangesButtonLabel: String = stringResource(R.string.cancel),
    sheetScrollState: LazyListState = rememberLazyListState(),
    isMaximized: Boolean = false,
    onDynamicHeightChange: (Boolean) -> Unit = {}
) {
    var showConfirmDialog by remember { mutableStateOf(false) }
    var showPermanentConfirmDialog by remember { mutableStateOf(false) }
    // Trash is the default; permanent must be picked explicitly every time
    // the sheet is opened.
    var permanentDelete by remember { mutableStateOf(false) }

    // Remembered on their inputs (N5): these are O(pending) passes
    // and ran on every recomposition (each toggle/revert in the
    // sheet), twice over once SummarySheetContent recomputed them.
    val permanentEligible = remember(pendingChanges, toDelete) {
        permanentEligibleChanges(pendingChanges, toDelete)
    }
    val selectedDelete = remember(toDelete) { selectedDeleteChanges(toDelete) }
    val selectedDeleteBytes = remember(selectedDelete) {
        selectedDelete.sumOf { it.item.size }
    }
    val effectivePermanentDelete = permanentDelete && permanentEligible.isNotEmpty()
    val hasScreenshotOriginals = selectedDelete.size > permanentEligible.size

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(stringResource(R.string.confirm_changes_title)) },
            text = { Text(stringResource(R.string.confirm_changes_body)) },
            confirmButton = {
                Button(onClick = {
                    showConfirmDialog = false
                    onConfirm(false)
                }) {
                    Text(applyChangesButtonLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text(cancelChangesButtonLabel)
                }
            }
        )
    }

    if (showPermanentConfirmDialog) {
        val permanentBytes = permanentEligible.sumOf { it.item.size }
        AlertDialog(
            onDismissRequest = { showPermanentConfirmDialog = false },
            title = { Text(stringResource(R.string.review_permanent_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        pluralStringResource(
                            R.plurals.review_permanent_confirm_body,
                            permanentEligible.size,
                            permanentEligible.size,
                            Formatters.fileSize(permanentBytes)
                        )
                    )
                    if (hasScreenshotOriginals) {
                        Text(stringResource(R.string.review_screenshot_originals_trash_note))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermanentConfirmDialog = false
                        onConfirm(true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.review_delete_mode_permanent))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermanentConfirmDialog = false }) {
                    Text(cancelChangesButtonLabel)
                }
            }
        )
    }

    SummarySheetContent(
        pendingChanges = pendingChanges,
        toDelete = toDelete,
        toKeep = toKeep,
        toConvert = toConvert,
        groupedMoves = groupedMoves,
        isApplyingChanges = isApplyingChanges,
        folderIdNameMap = folderIdNameMap,
        viewMode = viewMode,
        onToggleViewMode = onToggleViewMode,
        onDismiss = onDismiss,
        permanentDelete = effectivePermanentDelete,
        permanentEligibleCount = permanentEligible.size,
        selectedDeleteCount = selectedDelete.size,
        selectedDeleteBytes = selectedDeleteBytes,
        hasScreenshotOriginals = hasScreenshotOriginals,
        onPermanentDeleteChange = { permanentDelete = it },
        onApplyClick = {
            if (pendingChanges.isNotEmpty()) {
                if (effectivePermanentDelete) {
                    showPermanentConfirmDialog = true
                } else {
                    showConfirmDialog = true
                }
            }
        },
        onResetChanges = onResetChanges,
        onRevertChange = onRevertChange,
        applyChangesButtonLabel = applyChangesButtonLabel,
        cancelChangesButtonLabel = cancelChangesButtonLabel,
        sheetScrollState = sheetScrollState,
        isMaximized = isMaximized,
        onDynamicHeightChange = onDynamicHeightChange
    )
}

@Composable
private fun RevertableSheetItemCard(
    change: PendingChange,
    viewMode: SummaryViewMode,
    onRevert: () -> Unit
) {
    Box {
        SheetItemCard(
            item = change.item,
            viewMode = viewMode,
            modifier = Modifier.fillMaxWidth()
        )
        IconButton(
            onClick = onRevert,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                .size(48.dp)
        ) {
            Icon(
                imageVector = AppIcons.Filled.Restore,
                contentDescription = stringResource(R.string.undo_last_action),
                tint = Color.White,
                modifier = Modifier.padding(4.dp)
            )
        }
    }
}

/**
 * Trash (default) vs permanent deletion choice, with the count and total
 * size of the items currently selected for deletion.
 */
@Composable
private fun DeleteModeSelector(
    permanentDelete: Boolean,
    permanentEligibleCount: Int,
    selectedCount: Int,
    selectedBytes: Long,
    hasScreenshotOriginals: Boolean,
    enabled: Boolean,
    onPermanentDeleteChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = stringResource(R.string.review_delete_mode_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() }
        )
        Column(modifier = Modifier.selectableGroup()) {
            DeleteModeOption(
                selected = !permanentDelete,
                enabled = enabled,
                title = stringResource(R.string.review_delete_mode_trash),
                description = stringResource(R.string.review_delete_mode_trash_desc),
                onClick = { onPermanentDeleteChange(false) }
            )
            DeleteModeOption(
                selected = permanentDelete,
                // Nothing here can be deleted permanently (e.g. only
                // screenshot originals, which always go to the trash).
                enabled = enabled && permanentEligibleCount > 0,
                title = stringResource(R.string.review_delete_mode_permanent),
                description = stringResource(R.string.review_delete_mode_permanent_desc),
                onClick = { onPermanentDeleteChange(true) }
            )
        }
        Text(
            text = pluralStringResource(
                R.plurals.review_selected_for_deletion,
                selectedCount,
                selectedCount,
                Formatters.fileSize(selectedBytes)
            ),
            style = MaterialTheme.typography.bodyMedium
        )
        if (hasScreenshotOriginals) {
            Text(
                text = stringResource(R.string.review_screenshot_originals_trash_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeleteModeOption(
    selected: Boolean,
    enabled: Boolean,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {}
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * One item in the to-delete grid. The checkbox starts checked; unchecking
 * it deselects the item by reverting its pending change ([onDeselect]),
 * which removes it from the review.
 */
@Composable
private fun DeleteReviewCell(
    change: PendingChange,
    enabled: Boolean,
    onDeselect: () -> Unit
) {
    val deselectLabel = stringResource(R.string.review_deselect_item, change.item.displayName)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box {
            SheetItemCard(
                item = change.item,
                viewMode = SummaryViewMode.GRID,
                modifier = Modifier.fillMaxWidth()
            )
            Checkbox(
                checked = true,
                onCheckedChange = { checked -> if (!checked) onDeselect() },
                enabled = enabled,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        CircleShape
                    )
                    // Keep the checked state explicit alongside the label:
                    // a bare contentDescription can mask the toggle state
                    // in TalkBack announcements.
                    .semantics {
                        contentDescription = deselectLabel
                        toggleableState = ToggleableState.On
                    }
            )
        }
        Text(
            text = change.item.displayName,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = Formatters.fileSize(change.item.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** One move group with its distinct/chunked rows precomputed (N5). */
private data class MoveSection(
    val folderId: String,
    val totalCount: Int,
    val distinct: List<PendingChange>,
    val rows: List<List<PendingChange>>
)

private const val LIST_MODE_THRESHOLD = 8
private const val GRID_MODE_THRESHOLD = 8
private const val COMPACT_MODE_THRESHOLD = 9

@Composable
private fun calculateRowCount(
    viewMode: SummaryViewMode,
    pendingChanges: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>
): Int {
    var rowCount: Double = 0.0

    if (groupedMoves.isNotEmpty()) rowCount += groupedMoves.size * 0.5
    // Delete-mode selector plus the to-delete header.
    if (toDelete.isNotEmpty()) rowCount += 2.5
    if (toKeep.isNotEmpty()) rowCount += 0.5
    if (toConvert.isNotEmpty()) rowCount += 0.5

    // The to-delete section is always a 4-column grid, whatever the view mode.
    rowCount += ceil(toDelete.size / 4.0)
    when (viewMode) {
        SummaryViewMode.LIST -> {
            rowCount += (pendingChanges.size - toDelete.size).coerceAtLeast(0)
        }
        SummaryViewMode.GRID -> {
            val columns = 4.0
            groupedMoves.forEach { (_, changes) -> rowCount += ceil(changes.size / columns) }
            rowCount += ceil(toKeep.size / columns)
            rowCount += ceil(toConvert.size / columns)
        }
        SummaryViewMode.COMPACT -> {
            val columns = 8.0
            groupedMoves.forEach { (_, changes) -> rowCount += ceil(changes.size / columns) }
            rowCount += ceil(toKeep.size / columns)
            rowCount += ceil(toConvert.size / columns)
        }
    }
    return ceil(rowCount).toInt()
}


@SuppressLint("ConfigurationScreenWidthHeight")
@Composable
private fun SummarySheetContent(
    pendingChanges: List<PendingChange>,
    toDelete: List<PendingChange>,
    toKeep: List<PendingChange>,
    toConvert: List<PendingChange>,
    groupedMoves: List<Pair<String, List<PendingChange>>>,
    isApplyingChanges: Boolean,
    folderIdNameMap: Map<String, String>,
    viewMode: SummaryViewMode,
    onToggleViewMode: () -> Unit,
    onDismiss: () -> Unit,
    permanentDelete: Boolean,
    permanentEligibleCount: Int,
    selectedDeleteCount: Int,
    selectedDeleteBytes: Long,
    hasScreenshotOriginals: Boolean,
    onPermanentDeleteChange: (Boolean) -> Unit,
    onApplyClick: () -> Unit,
    onResetChanges: () -> Unit,
    onRevertChange: (PendingChange) -> Unit,
    applyChangesButtonLabel: String,
    cancelChangesButtonLabel: String,
    sheetScrollState: LazyListState,
    isMaximized: Boolean,
    onDynamicHeightChange: (Boolean) -> Unit
) {
    val configuration = LocalConfiguration.current
    val screenHeight = configuration.screenHeightDp.dp
    val isGestureMode = rememberIsUsingGestureNavigation()

    val threshold = when (viewMode) {
        SummaryViewMode.LIST -> LIST_MODE_THRESHOLD
        SummaryViewMode.GRID -> GRID_MODE_THRESHOLD
        SummaryViewMode.COMPACT -> COMPACT_MODE_THRESHOLD
    }

    val totalRowCount = calculateRowCount(
        viewMode = viewMode,
        pendingChanges = pendingChanges,
        groupedMoves = groupedMoves,
        toDelete = toDelete,
        toKeep = toKeep,
        toConvert = toConvert
    )

    val shouldMaximize = isMaximized && totalRowCount > threshold

    LaunchedEffect(shouldMaximize) {
        onDynamicHeightChange(shouldMaximize)
    }

    // Distinct/chunked section rows, remembered (N5): the LazyColumn
    // DSL below re-ran distinctBy+chunked over every section on each
    // recomposition of the sheet.
    val deleteRows = remember(toDelete) {
        toDelete.distinctBy { it.item.id }.chunked(4)
    }
    val moveSections = remember(groupedMoves, viewMode) {
        groupedMoves.map { (folderId, changes) ->
            val distinct = changes.distinctBy { it.item.id }
            MoveSection(
                folderId = folderId,
                totalCount = changes.size,
                distinct = distinct,
                rows = if (viewMode == SummaryViewMode.LIST) {
                    emptyList()
                } else {
                    distinct.chunked(if (viewMode == SummaryViewMode.GRID) 4 else 8)
                }
            )
        }
    }
    val convertDistinct = remember(toConvert) { toConvert.distinctBy { it.item.id } }
    val convertRows = remember(convertDistinct, viewMode) {
        if (viewMode == SummaryViewMode.LIST) {
            emptyList()
        } else {
            convertDistinct.chunked(if (viewMode == SummaryViewMode.GRID) 4 else 8)
        }
    }
    val keepRows = remember(toKeep, viewMode) {
        if (viewMode == SummaryViewMode.LIST) {
            emptyList()
        } else {
            toKeep.chunked(if (viewMode == SummaryViewMode.GRID) 4 else 8)
        }
    }

    // Never let the sheet content measure taller than the visible
    // sheet: fillMaxSize here could push the action bar below the
    // screen edge on large reviews (only the top sliver of the
    // buttons visible, labels clipped). Cap the content below the
    // drag handle/status area and let the list take the remainder.
    val maxContentHeight = (screenHeight - 32.dp).coerceAtLeast(320.dp)
    val containerModifier = if (shouldMaximize) {
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxContentHeight)
            .padding(top = 8.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxContentHeight)
            .wrapContentHeight()
            .padding(top = 8.dp)
    }
    // Reserve header + delete-mode selector + action bar so the
    // non-maximized list can never squeeze the actions off-screen.
    val reservedHeight = if (toDelete.isNotEmpty()) 360.dp else 176.dp
    val maxListHeight = minOf(
        screenHeight * 0.65f,
        (maxContentHeight - reservedHeight).coerceAtLeast(160.dp)
    )

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.review_title, pendingChanges.size),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            IconButton(onClick = onToggleViewMode) {
                Icon(
                    imageVector = when (viewMode) {
                        SummaryViewMode.LIST -> AppIcons.AutoMirrored.Filled.List
                        SummaryViewMode.GRID -> AppIcons.Filled.GridView
                        SummaryViewMode.COMPACT -> AppIcons.Filled.Apps
                    },
                    contentDescription = stringResource(R.string.toggle_view_mode)
                )
            }
        }

        if (toDelete.isNotEmpty()) {
            DeleteModeSelector(
                permanentDelete = permanentDelete,
                permanentEligibleCount = permanentEligibleCount,
                selectedCount = selectedDeleteCount,
                selectedBytes = selectedDeleteBytes,
                hasScreenshotOriginals = hasScreenshotOriginals,
                enabled = !isApplyingChanges,
                onPermanentDeleteChange = onPermanentDeleteChange
            )
        }

        Box(
            modifier = if (shouldMaximize) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxListHeight)
                    .wrapContentHeight(Alignment.Top)
            }
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = sheetScrollState,
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                if (toDelete.isNotEmpty()) {
                    item {
                        CategoryHeader(
                            title = stringResource(R.string.review_delete_header, toDelete.size),
                            icon = AppIcons.Filled.Delete,
                            iconTint = MaterialTheme.colorScheme.error
                        )
                    }
                    // Always a grid with a checkbox per item: unchecking
                    // deselects the item by reverting its pending change.
                    val columns = 4
                    items(
                        deleteRows,
                        key = { row -> "delete_" + row.joinToString { it.item.id } }
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (i in 0 until columns) {
                                val change = row.getOrNull(i)
                                if (change != null) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        DeleteReviewCell(
                                            change = change,
                                            enabled = !isApplyingChanges,
                                            onDeselect = { onRevertChange(change) }
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                moveSections.forEach { section ->
                    item {
                        val folderName = folderIdNameMap[section.folderId] ?: section.folderId.substringAfterLast('/')
                        CategoryHeader(title = stringResource(R.string.move_to_folder_header, folderName, section.totalCount), icon = AppIcons.AutoMirrored.Filled.DriveFileMove, iconTint = MaterialTheme.colorScheme.primary)
                    }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(section.distinct, key = { "move_${it.item.id}" }) { change ->
                            MediaItemRow(change = change, subtitle = null, onRevert = { onRevertChange(change) })
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(section.rows, key = { row -> row.joinToString { it.item.id } }) { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                for (i in 0 until columns) {
                                    val change = row.getOrNull(i)
                                    if (change != null) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            RevertableSheetItemCard(
                                                change = change,
                                                viewMode = viewMode,
                                                onRevert = { onRevertChange(change) }
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                if (toConvert.isNotEmpty()) {
                    item { CategoryHeader(title = stringResource(R.string.convert_to_image_header, toConvert.size), icon = AppIcons.Filled.Image, iconTint = MaterialTheme.colorScheme.tertiary) }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(convertDistinct, key = { "convert_${it.item.id}" }) { change ->
                            MediaItemRow(change = change, subtitle = null, onRevert = { onRevertChange(change) })
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(convertRows, key = { row -> row.joinToString { it.item.id } }) { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                for (i in 0 until columns) {
                                    val change = row.getOrNull(i)
                                    if (change != null) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            RevertableSheetItemCard(
                                                change = change,
                                                viewMode = viewMode,
                                                onRevert = { onRevertChange(change) }
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                if (toKeep.isNotEmpty()) {
                    item { CategoryHeader(title = stringResource(R.string.keep_header, toKeep.size), icon = AppIcons.Filled.Check, iconTint = MaterialTheme.colorScheme.secondary) }
                    if (viewMode == SummaryViewMode.LIST) {
                        items(toKeep, key = { "keep_${it.item.id}" }) { change ->
                            MediaItemRow(change = change, subtitle = stringResource(R.string.current_path_prefix, change.item.bucketName), onRevert = { onRevertChange(change) })
                        }
                    } else {
                        val columns = if (viewMode == SummaryViewMode.GRID) 4 else 8
                        items(keepRows, key = { row -> row.joinToString { it.item.id } }) { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                for (i in 0 until columns) {
                                    val change = row.getOrNull(i)
                                    if (change != null) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            RevertableSheetItemCard(
                                                change = change,
                                                viewMode = viewMode,
                                                onRevert = { onRevertChange(change) }
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            FastScrollbar(
                state = sheetScrollState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = if (isGestureMode) 8.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Reset/dismiss disabled during an apply (R14): resetting
            // is refused by the ViewModel then, and dismissing would
            // hide the in-progress apply with no progress UI.
            OutlinedButton(
                onClick = { if (!isApplyingChanges) { onResetChanges(); onDismiss() } },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = cancelChangesButtonLabel },
                enabled = !isApplyingChanges
            ) {
                Text(
                    cancelChangesButtonLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onApplyClick,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = applyChangesButtonLabel },
                enabled = !isApplyingChanges && pendingChanges.isNotEmpty()
            ) {
                if (isApplyingChanges) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    applyChangesButtonLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CategoryHeader(title: String, icon: ImageVector, iconTint: Color) {
    Column {
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun MediaItemRow(change: PendingChange, subtitle: String? = null, onRevert: () -> Unit) {
    Row(modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            SheetItemCard(item = change.item, viewMode = SummaryViewMode.LIST)
            IconButton(
                onClick = onRevert,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    .size(48.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Filled.Restore,
                    contentDescription = stringResource(R.string.undo_last_action),
                    tint = Color.White,
                    modifier = Modifier.padding(4.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = change.item.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
