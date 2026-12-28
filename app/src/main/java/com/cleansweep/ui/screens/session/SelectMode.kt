/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.cleansweep.ui.screens.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleansweep.R
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthSession
import com.cleansweep.domain.session.MonthSort
import com.cleansweep.domain.session.SessionMode
import com.cleansweep.ui.icons.AppIcons
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectModeChips(
    mode: SessionMode,
    onModeChange: (SessionMode) -> Unit,
    filter: MediaTypeFilter,
    onFilterChange: (MediaTypeFilter) -> Unit,
    sort: MonthSort,
    onSortChange: (MonthSort) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterMenu by remember { mutableStateOf(false) }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            FilterChip(
                selected = mode == SessionMode.MONTH,
                onClick = { onModeChange(SessionMode.MONTH) },
                label = { Text(stringResource(R.string.select_mode_month)) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
        item {
            FilterChip(
                selected = mode == SessionMode.FOLDER,
                onClick = { onModeChange(SessionMode.FOLDER) },
                label = { Text(stringResource(R.string.select_mode_folder)) },
                leadingIcon = { Icon(AppIcons.Filled.Folder, contentDescription = null) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
        item {
            Box {
                FilterChip(
                    selected = filter != MediaTypeFilter.ALL,
                    onClick = { filterMenu = true },
                    label = { Text(stringResource(R.string.select_mode_filters)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                    MediaTypeFilter.entries.forEach { f ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        when (f) {
                                            MediaTypeFilter.ALL -> R.string.select_mode_filter_all
                                            MediaTypeFilter.IMAGES -> R.string.select_mode_filter_images
                                            MediaTypeFilter.VIDEOS -> R.string.select_mode_filter_videos
                                        }
                                    )
                                )
                            },
                            onClick = { onFilterChange(f); filterMenu = false },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
        item {
            FilterChip(
                selected = false,
                onClick = {
                    onSortChange(
                        if (sort == MonthSort.NEWEST_FIRST) MonthSort.OLDEST_FIRST else MonthSort.NEWEST_FIRST
                    )
                },
                label = {
                    Text(
                        stringResource(
                            if (sort == MonthSort.NEWEST_FIRST) R.string.select_mode_latest_first
                            else R.string.select_mode_oldest_first
                        )
                    )
                },
                leadingIcon = { Icon(AppIcons.AutoMirrored.Filled.Sort, contentDescription = null) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
}

@Composable
fun MonthBucketList(
    months: List<MonthSession>,
    isLoading: Boolean,
    onMonthSelected: (MonthSession) -> Unit,
    modifier: Modifier = Modifier
) {
    if (isLoading && months.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (months.isEmpty()) {
        Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.select_mode_months_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(months, key = { it.month.toString() }) { month ->
            MonthBucketRow(month = month, onClick = { onMonthSelected(month) })
        }
    }
}

@Composable
private fun MonthBucketRow(month: MonthSession, onClick: () -> Unit) {
    val label = remember(month.month) {
        month.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
    val description = stringResource(
        R.string.select_mode_month_a11y, label, month.reviewedCount, month.totalCount
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val context = LocalContext.current
            val density = LocalDensity.current
            val thumbnailPx = with(density) { 72.dp.roundToPx() }
            val thumbnailUri = month.items.firstOrNull()?.uri
            val thumbnailRequest = remember(thumbnailUri, context, thumbnailPx) {
                ImageRequest.Builder(context)
                    .data(thumbnailUri)
                    .size(thumbnailPx, thumbnailPx)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = thumbnailRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (month.isComplete) TextDecoration.LineThrough else null
                )
                Text(
                    "${month.reviewedCount}/${month.totalCount}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (month.totalCount == 0) 0f else month.reviewedCount.toFloat() / month.totalCount },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Surface(
                shape = CircleShape,
                color = if (month.isComplete) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        AppIcons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                        tint = if (month.isComplete) MaterialTheme.colorScheme.onPrimaryContainer
                               else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
