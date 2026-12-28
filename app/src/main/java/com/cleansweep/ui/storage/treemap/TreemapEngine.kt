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

import kotlin.math.max
import kotlin.math.min

/**
 * Pure squarified-treemap layout: sizes in, rectangles out.
 *
 * Properties the UI can rely on:
 * - read-only and side-effect free; no I/O, no Android types, unit-testable
 *   on the JVM;
 * - deterministic for a given input list (ties keep input order);
 * - cell areas are proportional to byte sizes, except that items too small
 *   or too numerous are merged into a single aggregate cell whose area is
 *   still proportional to their combined size;
 * - degenerate input (empty list, non-positive sizes, zero-area bounds,
 *   NaN bounds) yields [TreemapLayout.EMPTY] or drops the bad items instead
 *   of crashing or emitting NaN rectangles.
 */
object TreemapEngine {

    /**
     * Lays [items] out inside [bounds].
     *
     * The caller owns padding: pass already-inset bounds, or inset each
     * cell rectangle with [TreemapRect.insetBy] when drawing gaps.
     */
    fun layout(
        items: List<TreemapItem>,
        bounds: TreemapRect,
        options: TreemapOptions = TreemapOptions(),
    ): TreemapLayout {
        if (!bounds.left.isFinite() || !bounds.top.isFinite() ||
            !bounds.right.isFinite() || !bounds.bottom.isFinite() ||
            bounds.width <= 0f || bounds.height <= 0f
        ) {
            return TreemapLayout.EMPTY.copy(ignoredCount = items.size)
        }

        val positive = items.filter { it.sizeBytes > 0L }
        val ignored = items.size - positive.size
        if (positive.isEmpty()) {
            return TreemapLayout.EMPTY.copy(ignoredCount = ignored)
        }

        // Descending size; stable sort keeps input order for equal sizes.
        val sorted = positive.sortedByDescending { it.sizeBytes }
        val total = sorted.sumOf { it.sizeBytes }

        val prepared = aggregate(sorted, total, options)
        val areas = prepared.map { entry ->
            entry.item.sizeBytes.toDouble() / total.toDouble() * bounds.area.toDouble()
        }

        val rects = squarify(areas, bounds)
        val cells = prepared.mapIndexed { index, entry ->
            TreemapCell(
                item = entry.item,
                rect = rects[index],
                share = (entry.item.sizeBytes.toDouble() / total.toDouble()).toFloat(),
                aggregatedCount = entry.aggregatedCount,
            )
        }
        return TreemapLayout(cells = cells, totalBytes = total, ignoredCount = ignored)
    }

    private data class Prepared(val item: TreemapItem, val aggregatedCount: Int = 0)

    /**
     * Merges the tail of [sorted] (descending) into one aggregate entry when
     * there are more items than [TreemapOptions.maxCells] or items fall below
     * [TreemapOptions.minShare]. At least the largest item always stays
     * individual, so a single dominant file is never hidden inside "Other".
     */
    private fun aggregate(
        sorted: List<TreemapItem>,
        total: Long,
        options: TreemapOptions,
    ): List<Prepared> {
        val maxCells = options.maxCells.coerceAtLeast(1)
        val minShare = options.minShare.coerceIn(0f, 1f)

        var keep = sorted.size
        if (keep > maxCells) {
            // Reserve one slot for the aggregate cell itself.
            keep = max(1, maxCells - 1)
        }
        if (minShare > 0f) {
            val threshold = total.toDouble() * minShare.toDouble()
            var aboveThreshold = 0
            while (aboveThreshold < sorted.size &&
                sorted[aboveThreshold].sizeBytes.toDouble() >= threshold
            ) {
                aboveThreshold++
            }
            keep = min(keep, max(1, aboveThreshold))
        }
        if (keep >= sorted.size) {
            return sorted.map { Prepared(it) }
        }

        val head = sorted.subList(0, keep).map { Prepared(it) }
        val tail = sorted.subList(keep, sorted.size)
        val aggregateItem = TreemapItem(
            id = options.aggregateId,
            label = options.aggregateLabel,
            sizeBytes = tail.sumOf { it.sizeBytes },
        )
        return head + Prepared(aggregateItem, aggregatedCount = tail.size)
    }

    /**
     * Classic squarified layout: greedily build rows along the shorter side
     * of the remaining rectangle, extending a row only while it improves (or
     * keeps) the worst aspect ratio inside the row.
     *
     * [areas] must be positive and sum to the area of [bounds] (within
     * floating-point error); rectangles come back in input order.
     */
    private fun squarify(areas: List<Double>, bounds: TreemapRect): List<TreemapRect> {
        val result = arrayOfNulls<TreemapRect>(areas.size)
        var remaining = bounds
        var index = 0

        while (index < areas.size) {
            val side = min(remaining.width, remaining.height).toDouble()
            if (side <= 0.0) {
                // No space left (only reachable through rounding): collapse
                // the rest to zero-area cells at the far corner.
                for (i in index until areas.size) {
                    result[i] = TreemapRect(remaining.right, remaining.bottom, remaining.right, remaining.bottom)
                }
                break
            }

            // Grow the current row while the worst aspect ratio improves.
            var rowEnd = index + 1
            var rowWorst = worstRatio(areas, index, rowEnd, side)
            while (rowEnd < areas.size) {
                val candidateWorst = worstRatio(areas, index, rowEnd + 1, side)
                if (candidateWorst > rowWorst) break
                rowWorst = candidateWorst
                rowEnd++
            }

            remaining = placeRow(areas, index, rowEnd, remaining, result)
            index = rowEnd
        }

        return result.map { it ?: TreemapRect(bounds.right, bounds.bottom, bounds.right, bounds.bottom) }
    }

    /** Worst (largest) aspect ratio of areas[from until to] in a row along [side]. */
    private fun worstRatio(areas: List<Double>, from: Int, to: Int, side: Double): Double {
        var sum = 0.0
        var largest = 0.0
        var smallest = Double.MAX_VALUE
        for (i in from until to) {
            val area = areas[i]
            sum += area
            if (area > largest) largest = area
            if (area < smallest) smallest = area
        }
        if (sum <= 0.0 || smallest <= 0.0) return Double.MAX_VALUE
        val sideSquared = side * side
        val sumSquared = sum * sum
        return max(sideSquared * largest / sumSquared, sumSquared / (sideSquared * smallest))
    }

    /**
     * Places areas[from until to] as one strip inside [remaining], writes
     * their rectangles into [result], and returns the leftover rectangle.
     * The strip runs along the shorter side so cells stay near-square.
     */
    private fun placeRow(
        areas: List<Double>,
        from: Int,
        to: Int,
        remaining: TreemapRect,
        result: Array<TreemapRect?>,
    ): TreemapRect {
        var rowArea = 0.0
        for (i in from until to) rowArea += areas[i]

        return if (remaining.width <= remaining.height) {
            // Horizontal strip across the top, cells side by side.
            val stripHeight = (rowArea / remaining.width.toDouble()).toFloat()
                .coerceAtMost(remaining.height)
            var x = remaining.left
            for (i in from until to) {
                val cellWidth = if (stripHeight > 0f) {
                    (areas[i] / stripHeight.toDouble()).toFloat()
                } else {
                    0f
                }
                val right = if (i == to - 1) remaining.right else min(remaining.right, x + cellWidth)
                result[i] = TreemapRect(x, remaining.top, right, remaining.top + stripHeight)
                x = right
            }
            TreemapRect(remaining.left, remaining.top + stripHeight, remaining.right, remaining.bottom)
        } else {
            // Vertical strip down the left, cells stacked.
            val stripWidth = (rowArea / remaining.height.toDouble()).toFloat()
                .coerceAtMost(remaining.width)
            var y = remaining.top
            for (i in from until to) {
                val cellHeight = if (stripWidth > 0f) {
                    (areas[i] / stripWidth.toDouble()).toFloat()
                } else {
                    0f
                }
                val bottom = if (i == to - 1) remaining.bottom else min(remaining.bottom, y + cellHeight)
                result[i] = TreemapRect(remaining.left, y, remaining.left + stripWidth, bottom)
                y = bottom
            }
            TreemapRect(remaining.left + stripWidth, remaining.top, remaining.right, remaining.bottom)
        }
    }
}
