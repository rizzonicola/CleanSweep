/*
 * CleanSweep (fork)
 * Copyright (c) 2026 Nicola Rizzo and contributors
 *
 * Storage treemap, rewritten for this fork. The idea of a read-only
 * squarified treemap for storage analysis comes from Cleanify
 * (mini-page/Cleanify, GPL-3.0-or-later), whose own engine credits the
 * Quarry app (Apache License 2.0, Tanvir). No Cleanify or Quarry code
 * is copied here; the layout below is an independent implementation of
 * the published squarified-treemap algorithm (Bruls, Huizing & van Wijk,
 * "Squarified Treemaps", 2000).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.storage.treemap

/**
 * One measurable thing the treemap can draw: a file, a folder total, a
 * media category, an app, anything with a byte size.
 *
 * The model is deliberately free of Android, `java.io.File` and path
 * semantics. Callers map their own data into items and map a tapped cell
 * back through [id]. Nothing in this package reads, moves or deletes
 * storage; it only turns sizes into rectangles.
 *
 * @property id stable caller-owned identifier, echoed back on selection.
 * @property label human-readable name for the cell.
 * @property sizeBytes size in bytes; values `<= 0` are ignored by layout.
 * @property group optional caller-owned grouping key (for example a media
 * category) usable for colouring; the engine never interprets it.
 */
data class TreemapItem(
    val id: String,
    val label: String,
    val sizeBytes: Long,
    val group: String? = null,
)

/** Axis-aligned rectangle in the caller's coordinate space (pixels or dp). */
data class TreemapRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x < right && y >= top && y < bottom

    /** This rectangle shrunk by [inset] on every side, never inverted. */
    fun insetBy(inset: Float): TreemapRect {
        if (inset <= 0f) return this
        val halfW = width / 2f
        val halfH = height / 2f
        val dx = inset.coerceAtMost(halfW)
        val dy = inset.coerceAtMost(halfH)
        return TreemapRect(left + dx, top + dy, right - dx, bottom - dy)
    }
}

/**
 * One laid-out cell.
 *
 * @property item the item drawn, or the synthetic aggregate item when
 * [aggregatedCount] is greater than zero.
 * @property rect where to draw it, inside the bounds given to the engine.
 * @property share fraction of the total laid-out size, in `0f..1f`.
 * @property aggregatedCount how many original items were merged into this
 * cell because they were too small or too numerous to draw individually;
 * zero for a normal cell. Aggregated cells must never be treated as a
 * single deletable target by the UI.
 */
data class TreemapCell(
    val item: TreemapItem,
    val rect: TreemapRect,
    val share: Float,
    val aggregatedCount: Int = 0,
) {
    val isAggregate: Boolean get() = aggregatedCount > 0
}

/**
 * Result of a layout pass.
 *
 * @property cells cells in descending size order.
 * @property totalBytes sum of the sizes that were actually laid out
 * (positive-sized items only).
 * @property ignoredCount items dropped because their size was not positive.
 */
data class TreemapLayout(
    val cells: List<TreemapCell>,
    val totalBytes: Long,
    val ignoredCount: Int,
) {
    /** Cell under a point, for tap handling; null when outside every cell. */
    fun cellAt(x: Float, y: Float): TreemapCell? =
        cells.firstOrNull { it.rect.contains(x, y) }

    companion object {
        val EMPTY = TreemapLayout(cells = emptyList(), totalBytes = 0L, ignoredCount = 0)
    }
}

/**
 * Layout knobs, all with safe defaults.
 *
 * @property maxCells hard cap on drawn cells; the smallest items beyond the
 * cap are merged into one aggregate cell. Must be at least 1.
 * @property minShare items whose share of the total is below this fraction
 * are merged into the aggregate cell instead of becoming invisible slivers.
 * `0f` disables share-based aggregation.
 * @property aggregateId id given to the synthetic aggregate item.
 * @property aggregateLabel label given to the synthetic aggregate item;
 * callers should pass a localized string.
 */
data class TreemapOptions(
    val maxCells: Int = 200,
    val minShare: Float = 0.0005f,
    val aggregateId: String = "__treemap_other__",
    val aggregateLabel: String = "Other",
)
