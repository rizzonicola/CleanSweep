/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 * Copyright (c) 2026 Nicola Rizzo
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

package com.cleansweep.widget

import android.content.Context

/**
 * Small, widget-owned summary of the most recently completed review session.
 *
 * This deliberately stores only aggregate counters and a timestamp: no file
 * names, paths, media identifiers, or other personal content. The widget is
 * informational only and never starts a scan, deletion, move, or cleanup.
 */
internal data class StorageInfoWidgetState(
    val lastSessionAtEpochMillis: Long = 0L,
    val reviewedCount: Int = 0,
    val keptCount: Int = 0,
    val removedCount: Int = 0,
    val freedBytes: Long = 0L,
) {
    val hasLastSession: Boolean
        get() = lastSessionAtEpochMillis > 0L
}

/**
 * Public integration point for recording a completed session.
 *
 * Call [recordLastSession] only after the app has finished applying a session
 * successfully. It updates the widget's private preferences and asks Android
 * to refresh placed widgets through an explicit, package-scoped broadcast.
 */
object StorageInfoWidgetStateStore {
    private const val PREFERENCES_NAME = "storage_info_widget"
    private const val KEY_LAST_SESSION_AT = "last_session_at_epoch_millis"
    private const val KEY_REVIEWED_COUNT = "reviewed_count"
    private const val KEY_KEPT_COUNT = "kept_count"
    private const val KEY_REMOVED_COUNT = "removed_count"
    private const val KEY_FREED_BYTES = "freed_bytes"

    fun recordLastSession(
        context: Context,
        reviewedCount: Int,
        keptCount: Int,
        removedCount: Int,
        freedBytes: Long,
        completedAtEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val appContext = context.applicationContext
        appContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SESSION_AT, completedAtEpochMillis.coerceAtLeast(0L))
            .putInt(KEY_REVIEWED_COUNT, reviewedCount.coerceAtLeast(0))
            .putInt(KEY_KEPT_COUNT, keptCount.coerceAtLeast(0))
            .putInt(KEY_REMOVED_COUNT, removedCount.coerceAtLeast(0))
            .putLong(KEY_FREED_BYTES, freedBytes.coerceAtLeast(0L))
            .apply()

        StorageInfoWidgetProvider.requestUpdate(appContext)
    }

    internal fun read(context: Context): StorageInfoWidgetState {
        val preferences = context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

        return StorageInfoWidgetState(
            lastSessionAtEpochMillis = preferences
                .getLong(KEY_LAST_SESSION_AT, 0L)
                .coerceAtLeast(0L),
            reviewedCount = preferences
                .getInt(KEY_REVIEWED_COUNT, 0)
                .coerceAtLeast(0),
            keptCount = preferences
                .getInt(KEY_KEPT_COUNT, 0)
                .coerceAtLeast(0),
            removedCount = preferences
                .getInt(KEY_REMOVED_COUNT, 0)
                .coerceAtLeast(0),
            freedBytes = preferences
                .getLong(KEY_FREED_BYTES, 0L)
                .coerceAtLeast(0L),
        )
    }
}
