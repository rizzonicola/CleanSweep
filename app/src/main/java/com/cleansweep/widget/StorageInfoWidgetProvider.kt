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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import android.widget.RemoteViews
import com.cleansweep.R
import com.cleansweep.ui.MainActivity
import java.text.DateFormat
import java.util.Date

/**
 * Informational home-screen widget.
 *
 * It shows primary-storage free space and the aggregate result of the last
 * completed session. Tapping it only opens [MainActivity]; the refresh button
 * only redraws the widget. There is intentionally no scan, cleanup, delete,
 * move, or generic deep-link action.
 */
class StorageInfoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { appWidgetId ->
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    private fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
    ) {
        val appContext = context.applicationContext
        val views = RemoteViews(appContext.packageName, R.layout.widget_storage_info)
        val storage = readPrimaryStorage()
        val state = StorageInfoWidgetStateStore.read(appContext)

        views.setTextViewText(
            R.id.widget_storage_free,
            if (storage == null) {
                appContext.getString(R.string.widget_storage_unavailable)
            } else {
                appContext.getString(
                    R.string.widget_storage_free_value,
                    Formatter.formatFileSize(appContext, storage.availableBytes),
                )
            },
        )
        views.setTextViewText(
            R.id.widget_storage_total,
            if (storage == null) {
                ""
            } else {
                appContext.getString(
                    R.string.widget_storage_total_value,
                    Formatter.formatFileSize(appContext, storage.totalBytes),
                )
            },
        )
        views.setTextViewText(
            R.id.widget_last_session,
            formatLastSession(appContext, state),
        )

        views.setOnClickPendingIntent(
            R.id.widget_storage_root,
            openAppPendingIntent(appContext, appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_storage_refresh,
            refreshPendingIntent(appContext, appWidgetId),
        )

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    private fun formatLastSession(
        context: Context,
        state: StorageInfoWidgetState,
    ): String {
        if (!state.hasLastSession) {
            return context.getString(R.string.widget_last_session_none)
        }

        val completedAt = DateFormat
            .getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(state.lastSessionAtEpochMillis))

        return context.getString(
            R.string.widget_last_session_value,
            completedAt,
            state.reviewedCount,
            state.keptCount,
            state.removedCount,
            Formatter.formatFileSize(context, state.freedBytes),
        )
    }

    private fun openAppPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            // Explicit component plus an explicit package: no generic deep
            // link and no chance for another app to intercept this action.
            setPackage(context.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        return PendingIntent.getActivity(
            context,
            appWidgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
        val intent = updateIntent(context, intArrayOf(appWidgetId))

        return PendingIntent.getBroadcast(
            context,
            // Keep refresh request codes distinct from open-app request codes.
            appWidgetId xor REFRESH_REQUEST_CODE_MASK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private data class StorageSnapshot(
        val availableBytes: Long,
        val totalBytes: Long,
    )

    private fun readPrimaryStorage(): StorageSnapshot? {
        return try {
            @Suppress("DEPRECATION")
            val primaryStorage = Environment.getExternalStorageDirectory()
            val statFs = StatFs(primaryStorage.absolutePath)
            StorageSnapshot(
                availableBytes = statFs.availableBytes.coerceAtLeast(0L),
                totalBytes = statFs.totalBytes.coerceAtLeast(0L),
            )
        } catch (_: RuntimeException) {
            null
        }
    }

    companion object {
        private const val REFRESH_REQUEST_CODE_MASK = 0x4000_0000

        /**
         * Requests a redraw of every placed widget using an explicit,
         * package-scoped broadcast addressed to this provider only.
         */
        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val appWidgetManager = AppWidgetManager.getInstance(appContext)
            val componentName = ComponentName(
                appContext,
                StorageInfoWidgetProvider::class.java,
            )
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isEmpty()) return

            appContext.sendBroadcast(updateIntent(appContext, appWidgetIds))
        }

        private fun updateIntent(context: Context, appWidgetIds: IntArray): Intent {
            return Intent(context, StorageInfoWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                setPackage(context.packageName)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
            }
        }
    }
}
