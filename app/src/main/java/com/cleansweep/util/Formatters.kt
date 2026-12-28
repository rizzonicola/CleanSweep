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

package com.cleansweep.util

import java.text.DateFormat
import java.text.DecimalFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

/**
 * Single, locale-aware formatting entry point for sizes, percentages,
 * counts and dates.
 *
 * Replaces the three dialects previously scattered in the UI
 * (hand-rolled `formatFileSize` copies in Swiper/SessionSetup,
 * `android.text.format.Formatter` calls, and `String.format(Locale.US, …)`
 * which forced "12.3%" even in Italian). Pure JVM so it is unit-testable;
 * callers pass [Locale.getDefault] unless they have a reason not to.
 */
object Formatters {

    private val sizeUnits = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    /** Human-readable byte size, e.g. "1,5 MB" in Italian, "1.5 MB" in English. */
    fun fileSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
        if (bytes < 1024) return "$bytes B"
        val group = (ln(bytes.toDouble()) / ln(1024.0)).toInt()
            .coerceIn(1, sizeUnits.lastIndex)
        val value = bytes / 1024.0.pow(group.toDouble())
        val number = DecimalFormat("#,##0.#", java.text.DecimalFormatSymbols(locale))
        return "${number.format(value)} ${sizeUnits[group]}"
    }

    /** Percentage with one decimal, locale decimal separator, e.g. "12,3%". */
    fun percent(value: Double, locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getPercentInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
        return format.format(value / 100.0)
    }

    /** Grouped integer count, e.g. "10.000" in Italian. */
    fun count(value: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value)

    /** Locale date + time, no hardcoded US pattern. */
    fun dateTime(epochMillis: Long, locale: Locale = Locale.getDefault()): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(Date(epochMillis))

    /** Locale date only. */
    fun date(epochMillis: Long, locale: Locale = Locale.getDefault()): String =
        DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(epochMillis))
}
