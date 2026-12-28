/*
 * CleanSweep (fork)
 * Copyright (c) 2026 Nicola Rizzo and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 */

package com.cleansweep.ui.screens.storage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleansweep.R
import com.cleansweep.ui.storage.treemap.StorageNode
import com.cleansweep.ui.storage.treemap.TreemapEngine
import com.cleansweep.ui.storage.treemap.TreemapOptions
import com.cleansweep.ui.storage.treemap.TreemapRect
import com.cleansweep.util.Formatters
import kotlin.math.abs

private enum class StorageView { TREEMAP, LIST }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(
    onNavigateUp: () -> Unit,
    viewModel: StorageViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var view by remember { mutableStateOf(StorageView.TREEMAP) }
    val current = state.current

    BackHandler(enabled = state.pathStack.size > 1) { viewModel.goUp() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bonifica_storage_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (state.pathStack.size > 1) viewModel.goUp() else onNavigateUp()
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(
                                if (state.pathStack.size > 1) {
                                    R.string.bonifica_storage_up
                                } else {
                                    R.string.bonifica_back
                                },
                            ),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::scan, enabled = !state.loading) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.bonifica_storage_rescan),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                stringResource(R.string.bonifica_storage_readonly_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (state.truncated) {
                Text(
                    stringResource(R.string.bonifica_storage_truncated),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            Breadcrumb(
                pathStack = state.pathStack,
                onLevel = viewModel::goToLevel,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (current != null) {
                        stringResource(
                            R.string.bonifica_storage_total,
                            Formatters.fileSize(current.sizeBytes),
                            current.fileCount,
                        )
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = view == StorageView.TREEMAP,
                        onClick = { view = StorageView.TREEMAP },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = {
                            Icon(
                                Icons.Filled.GridView,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    ) { Text(stringResource(R.string.bonifica_storage_view_treemap)) }
                    SegmentedButton(
                        selected = view == StorageView.LIST,
                        onClick = { view = StorageView.LIST },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Filled.List,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    ) { Text(stringResource(R.string.bonifica_storage_view_list)) }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    state.loading -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.bonifica_storage_scanning))
                    }
                    state.error -> Text(
                        stringResource(R.string.bonifica_storage_error),
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    current == null || current.sizeBytes <= 0L -> Text(
                        stringResource(R.string.bonifica_storage_empty),
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    view == StorageView.TREEMAP -> TreemapCanvas(
                        node = current,
                        onOpenFolder = viewModel::openFolder,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    else -> StorageList(
                        node = current,
                        onOpenFolder = viewModel::openFolder,
                    )
                }
            }
        }
    }
}

@Composable
private fun Breadcrumb(pathStack: List<String>, onLevel: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pathStack.forEachIndexed { index, path ->
            val label = if (path.isEmpty()) {
                stringResource(R.string.bonifica_storage_root)
            } else {
                path.substringAfterLast('/')
            }
            FilterChip(
                selected = index == pathStack.lastIndex,
                onClick = { onLevel(index) },
                label = { Text(label, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun TreemapCanvas(
    node: StorageNode,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val aggregateLabel = stringResource(R.string.bonifica_storage_other)
    val folderPaths = remember(node) { node.children.map { it.path }.toSet() }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelColor = Color.White
    val description = stringResource(R.string.bonifica_storage_title) + ": " +
        (node.name.ifEmpty { stringResource(R.string.bonifica_storage_root) }) + ", " +
        Formatters.fileSize(node.sizeBytes)

    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val layout = remember(node, widthPx, heightPx, aggregateLabel) {
            TreemapEngine.layout(
                items = node.levelItems(),
                bounds = TreemapRect(0f, 0f, widthPx, heightPx),
                options = TreemapOptions(aggregateLabel = aggregateLabel),
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(layout) {
                    detectTapGestures { offset ->
                        val cell = layout.cellAt(offset.x, offset.y) ?: return@detectTapGestures
                        // Only real folders drill down; files and the
                        // aggregate cell are never actionable here.
                        if (!cell.isAggregate && cell.item.id in folderPaths) {
                            onOpenFolder(cell.item.id)
                        }
                    }
                },
        ) {
            for (cell in layout.cells) {
                val rect = cell.rect.insetBy(1.5f)
                if (rect.width <= 0f || rect.height <= 0f) continue
                drawRect(
                    color = cellColor(cell.item.id, cell.isAggregate),
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width, rect.height),
                )
                if (rect.width > 72f && rect.height > 36f) {
                    val label = cell.item.label
                    val measured = textMeasurer.measure(
                        text = label,
                        style = TextStyle(color = labelColor, fontSize = 12.sp),
                        maxLines = 1,
                    )
                    if (measured.size.width < rect.width - 8f) {
                        drawText(
                            measured,
                            topLeft = Offset(rect.left + 4f, rect.top + 3f),
                        )
                    }
                    val sizeText = Formatters.fileSize(cell.item.sizeBytes)
                    val measuredSize = textMeasurer.measure(
                        text = sizeText,
                        style = TextStyle(color = labelColor, fontSize = 11.sp),
                        maxLines = 1,
                    )
                    if (measuredSize.size.width < rect.width - 8f &&
                        rect.height > 36f + measuredSize.size.height
                    ) {
                        drawText(
                            measuredSize,
                            topLeft = Offset(
                                rect.left + 4f,
                                rect.top + 5f + measured.size.height,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Deterministic muted palette; aggregate cell stays neutral grey. */
private fun cellColor(id: String, isAggregate: Boolean): Color {
    if (isAggregate) return Color(0xFF757575)
    val hue = (abs(id.hashCode()) % 360).toFloat()
    return Color.hsl(hue, saturation = 0.45f, lightness = 0.42f)
}

/** Accessible alternative to the treemap: same level, plain list. */
@Composable
private fun StorageList(
    node: StorageNode,
    onOpenFolder: (String) -> Unit,
) {
    val total = node.sizeBytes.coerceAtLeast(1L)
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(node.children, key = { "d:" + it.path }) { child ->
            ListItem(
                leadingContent = {
                    Icon(
                        Icons.Filled.Folder,
                        contentDescription = stringResource(R.string.bonifica_folder),
                    )
                },
                headlineContent = {
                    Text(child.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Text(
                        Formatters.fileSize(child.sizeBytes) + " · " +
                            stringResource(R.string.bonifica_storage_files_count, child.fileCount) +
                            " · " + stringResource(
                                R.string.bonifica_storage_share,
                                Formatters.percent(child.sizeBytes * 100.0 / total),
                            ),
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenFolder(child.path) }
                    .background(MaterialTheme.colorScheme.surface),
            )
        }
        items(node.files, key = { "f:" + it.path }) { file ->
            ListItem(
                leadingContent = {
                    Icon(Icons.Filled.InsertDriveFile, contentDescription = null)
                },
                headlineContent = {
                    Text(
                        file.path.substringAfterLast('/'),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = {
                    Text(
                        Formatters.fileSize(file.sizeBytes) + " · " + stringResource(
                            R.string.bonifica_storage_share,
                            Formatters.percent(file.sizeBytes * 100.0 / total),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
