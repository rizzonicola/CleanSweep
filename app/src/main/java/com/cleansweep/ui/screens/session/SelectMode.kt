/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.cleansweep.ui.screens.session

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cleansweep.R
import com.cleansweep.domain.session.MediaTypeFilter
import com.cleansweep.domain.session.MonthSession
import com.cleansweep.domain.session.MonthSort
import com.cleansweep.domain.session.MonthStatus
import com.cleansweep.domain.session.SessionMode
import com.cleansweep.ui.components.rememberReduceMotion
import com.cleansweep.ui.icons.AppIcons
import java.text.Normalizer
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The app locale: the configuration locale, so a language forced in the
 * app wins over the system one (the default locale does not follow
 * the forced configuration). Single source for month labels,
 * month search and settings section casing.
 */
@Composable
internal fun rememberAppLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        if (configuration.locales.isEmpty) Locale.ROOT else configuration.locales[0]
    }
}

/** Month-year pattern in [locale]; shared by labels and month search. */
internal fun monthYearFormatter(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", locale)

/** Localised "December 2026" label for [month], capitalised for titles. */
internal fun monthYearLabel(month: YearMonth, locale: Locale): String =
    month.format(monthYearFormatter(locale))
        .replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase(locale) else char.toString()
        }

/**
 * Accent-insensitive form for month search: "decembre" typed on a
 * French keyboard must match "décembre", "citta" style queries must
 * not depend on typing the exact IT/FR diacritics. NFD + strip
 * combining marks, plus the ligatures NFD does not decompose.
 */
private val combiningMarks = Regex("\\p{Mn}+")

internal fun normalizeForMonthSearch(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .replace("œ", "oe")
        .replace("æ", "ae")

@Composable
internal fun rememberMonthYearLabel(month: YearMonth?): String {
    val locale = rememberAppLocale()
    return remember(month, locale) { month?.let { monthYearLabel(it, locale) } ?: "" }
}

/** Pre-normalised EN/IT/FR synonyms for the unknown-date bucket. */
private val UNKNOWN_DATE_SEARCH_SYNONYMS = listOf(
    "unknown date", "unknown-date", "no date", "no reliable date",
    "senza data", "data sconosciuta", "data affidabile",
    "sans date", "date inconnue", "date fiable"
).map { normalizeForMonthSearch(it) }

/**
 * Month search matching, including the unknown-date bucket by its
 * localised title and common EN/IT/FR synonyms. [normalizedQuery] must
 * already be passed through [normalizeForMonthSearch].
 */
internal fun monthSessionMatchesSearch(
    session: MonthSession,
    normalizedQuery: String,
    monthFormatter: DateTimeFormatter,
    unknownDateLabel: String
): Boolean {
    if (normalizedQuery.isEmpty()) return true
    if (session.isUnknownDate) {
        return normalizeForMonthSearch(unknownDateLabel)
            .contains(normalizedQuery) ||
            UNKNOWN_DATE_SEARCH_SYNONYMS.any { it.contains(normalizedQuery) }
    }
    val month = session.month ?: return false
    return month.toString().contains(normalizedQuery) ||
        normalizeForMonthSearch(month.month.name).contains(normalizedQuery) ||
        normalizeForMonthSearch(month.format(monthFormatter)).contains(normalizedQuery)
}

/**
 * Primary home choice: Month vs Folder. This is the one control that decides
 * what the whole screen lists, so it gets the segmented treatment, full
 * width and the strongest container on the screen. Filter/sort live in
 * [MonthSecondaryControls] and are deliberately lighter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectModeChips(
    mode: SessionMode,
    onModeChange: (SessionMode) -> Unit,
    modifier: Modifier = Modifier
) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        SegmentedButton(
            selected = mode == SessionMode.MONTH,
            onClick = { onModeChange(SessionMode.MONTH) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp),
            colors = SegmentedButtonDefaults.colors(
                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                activeBorderColor = MaterialTheme.colorScheme.primary,
                inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant
            ),
            icon = {
                Icon(
                    AppIcons.Filled.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        ) {
            Text(
                text = stringResource(R.string.select_mode_month),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SegmentedButton(
            selected = mode == SessionMode.FOLDER,
            onClick = { onModeChange(SessionMode.FOLDER) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp),
            colors = SegmentedButtonDefaults.colors(
                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                activeBorderColor = MaterialTheme.colorScheme.primary,
                inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant
            ),
            icon = {
                Icon(
                    AppIcons.Filled.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        ) {
            Text(
                text = stringResource(R.string.select_mode_folder),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Secondary month controls (media filter, month order). Two equal-width
 * chips form one balanced pair under the segmented mode switch; icon and
 * label are centred inside each chip (the previous lazy row left the
 * content pushed to the left on wide screens). Labels ellipsize instead
 * of pushing the pair off-screen with long IT/FR text or large fonts.
 * Touch targets stay at 48dp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthSecondaryControls(
    filter: MediaTypeFilter,
    onFilterChange: (MediaTypeFilter) -> Unit,
    sort: MonthSort,
    onSortChange: (MonthSort) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterMenu by remember { mutableStateOf(false) }
    val filterLabel = stringResource(
        when (filter) {
            MediaTypeFilter.ALL -> R.string.select_mode_filter_all
            MediaTypeFilter.IMAGES -> R.string.select_mode_filter_images
            MediaTypeFilter.VIDEOS -> R.string.select_mode_filter_videos
        }
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            FilterChip(
                selected = filter != MediaTypeFilter.ALL,
                onClick = { filterMenu = true },
                label = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            AppIcons.Filled.FilterAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.select_mode_filters) +
                                " · " + filterLabel,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = filter != MediaTypeFilter.ALL,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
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
                                ),
                                fontWeight = if (f == filter) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (f == filter) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = { onFilterChange(f); filterMenu = false },
                        leadingIcon = {
                            if (f == filter) {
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
        FilterChip(
            selected = false,
            onClick = {
                onSortChange(
                    if (sort == MonthSort.NEWEST_FIRST) MonthSort.OLDEST_FIRST
                    else MonthSort.NEWEST_FIRST
                )
            },
            label = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        AppIcons.AutoMirrored.Filled.Sort,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (sort == MonthSort.NEWEST_FIRST) R.string.select_mode_latest_first
                            else R.string.select_mode_oldest_first
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            },
            colors = FilterChipDefaults.filterChipColors(
                containerColor = Color.Transparent,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = false,
                borderColor = MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
        )
    }
}

@Composable
fun MonthBucketList(
    months: List<MonthSession>,
    isLoading: Boolean,
    onMonthSelected: (MonthSession) -> Unit,
    modifier: Modifier = Modifier,
    filter: MediaTypeFilter = MediaTypeFilter.ALL,
    searchQuery: String = "",
    /** Library has month media before filter/search (empty-state cause). */
    hasMonthMedia: Boolean = months.isNotEmpty(),
    onClearSearch: () -> Unit = {},
    onClearFilter: () -> Unit = {}
) {
    if (isLoading && months.isEmpty()) {
        MonthListSkeleton(modifier = modifier)
        return
    }
    if (months.isEmpty()) {
        // Distinct causes, distinct exits: a search with no match and
        // a media-type filter with no items are not "no months", and
        // both offer the action that undoes them.
        val searching = searchQuery.isNotBlank()
        val filtering = filter != MediaTypeFilter.ALL && hasMonthMedia
        val messageRes = when {
            searching -> R.string.month_empty_search
            filtering && filter == MediaTypeFilter.IMAGES -> R.string.month_empty_filter_images
            filtering -> R.string.month_empty_filter_videos
            else -> R.string.select_mode_months_empty
        }
        Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Filled.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
                Text(
                    stringResource(messageRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (searching || filtering) {
                    OutlinedButton(
                        onClick = {
                            if (searching) onClearSearch()
                            if (filtering) onClearFilter()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            stringResource(
                                when {
                                    searching && filtering ->
                                        R.string.month_empty_clear_search_filter
                                    searching -> R.string.month_empty_clear_search
                                    else -> R.string.month_empty_clear_filter
                                }
                            )
                        )
                    }
                }
            }
        }
        return
    }
    Column(modifier = modifier.fillMaxSize()) {
        // Refreshing with data already on screen: a thin, non-blocking
        // indicator instead of replacing the list.
        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(months, key = { it.pendingKey }) { month ->
                MonthBucketRow(month = month, onClick = { onMonthSelected(month) })
            }
        }
    }
}

/** Placeholder cards while the first month load runs; pulses unless the
 *  system animator scale says the user prefers reduced motion. */
@Composable
private fun MonthListSkeleton(modifier: Modifier = Modifier) {
    val reduceMotion = rememberReduceMotion()
    // Held as State and read in graphicsLayer below: reading the value
    // in composition would recompose the whole skeleton every frame.
    val pulseAlpha: State<Float> = if (reduceMotion) {
        remember { mutableFloatStateOf(0.55f) }
    } else {
        val transition = rememberInfiniteTransition(label = "monthSkeletonPulse")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.7f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "monthSkeletonAlpha"
        )
    }
    val loadingDescription = stringResource(R.string.home_months_loading)
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = loadingDescription }
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(
                text = loadingDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        repeat(4) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = pulseAlpha.value }
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.55f)
                                .height(22.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier
                                .fillMaxWidth(0.75f)
                                .height(14.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthBucketRow(month: MonthSession, onClick: () -> Unit) {
    val label = if (month.isUnknownDate) {
        stringResource(R.string.month_unknown_date_title)
    } else {
        rememberMonthYearLabel(month.month)
    }
    val status = month.status
    // State is always spelled out in text; colour only reinforces it.
    val statusText = when (status) {
        MonthStatus.NOT_STARTED ->
            stringResource(R.string.month_status_not_started) + " · " +
                pluralStringResource(R.plurals.home_month_items, month.totalCount, month.totalCount)
        MonthStatus.IN_PROGRESS ->
            stringResource(
                R.string.month_status_in_progress,
                month.decidedCount,
                month.totalCount
            ) + " · " +
                pluralStringResource(R.plurals.month_remaining, month.remainingCount, month.remainingCount)
        // Filtered scope is declared, never implied: completing the
        // images of a month that still has videos must not read as
        // the whole month being done.
        MonthStatus.COMPLETE ->
            stringResource(
                when (month.filter) {
                    MediaTypeFilter.ALL -> R.string.month_status_complete
                    MediaTypeFilter.IMAGES -> R.string.month_status_complete_images
                    MediaTypeFilter.VIDEOS -> R.string.month_status_complete_videos
                }
            ) + " · " +
                pluralStringResource(R.plurals.home_month_items, month.totalCount, month.totalCount)
    }
    val scopeText = when (month.filter) {
        MediaTypeFilter.ALL -> null
        MediaTypeFilter.IMAGES -> stringResource(R.string.select_mode_filter_images)
        MediaTypeFilter.VIDEOS -> stringResource(R.string.select_mode_filter_videos)
    }
    val pendingText = if (month.pendingCount > 0) {
        pluralStringResource(R.plurals.month_pending_review, month.pendingCount, month.pendingCount)
    } else {
        null
    }
    val description = stringResource(
        if (month.isUnknownDate) R.string.select_mode_unknown_date_a11y
        else R.string.select_mode_month_a11y,
        label, month.decidedCount, month.totalCount
    ) + " " + statusText + (scopeText?.let { ". $it" } ?: "") +
        (pendingText?.let { ". $it" } ?: "")

    val statusColor = when (status) {
        MonthStatus.NOT_STARTED -> MaterialTheme.colorScheme.onSurfaceVariant
        MonthStatus.IN_PROGRESS -> MaterialTheme.colorScheme.primary
        MonthStatus.COMPLETE -> MaterialTheme.colorScheme.secondary
    }
    val containerColor = if (status == MonthStatus.COMPLETE) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (status == MonthStatus.COMPLETE) {
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    val reduceMotion = rememberReduceMotion()
    val progressTarget = if (month.totalCount == 0) {
        0f
    } else {
        (month.decidedCount.toFloat() / month.totalCount).coerceIn(0f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 450),
        label = "monthProgress"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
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
            MonthThumbnail(month = month)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (scopeText != null) {
                    Text(
                        text = scopeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (status == MonthStatus.COMPLETE) {
                        Icon(
                            imageVector = AppIcons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (pendingText != null) {
                    Text(
                        text = pendingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = statusColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = AppIcons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MonthThumbnail(month: MonthSession) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val thumbnailPx = with(density) { 72.dp.roundToPx() }
    val thumbnailUri = month.items.firstOrNull()?.uri
    val reduceMotion = rememberReduceMotion()
    val thumbnailRequest = remember(thumbnailUri, context, thumbnailPx, reduceMotion) {
        ImageRequest.Builder(context)
            .data(thumbnailUri)
            .size(thumbnailPx, thumbnailPx)
            .crossfade(!reduceMotion)
            .build()
    }
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        // Placeholder underneath: visible while loading, on error, and when
        // the month has no preview item at all.
        Icon(
            imageVector = AppIcons.Filled.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(28.dp)
        )
        if (thumbnailUri != null) {
            // Plain AsyncImage: the placeholder icon underneath covers
            // loading and error, so no subcomposition/spinner per row.
            AsyncImage(
                model = thumbnailRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
