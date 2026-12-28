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

package com.cleansweep.work

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.util.ThumbnailPrewarmer
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltWorker
class ProactiveIndexingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    // Injected dependencies
    private val mediaRepository: MediaRepository,
    private val thumbnailPrewarmer: ThumbnailPrewarmer
) : CoroutineWorker(appContext, workerParams) {

    private val logTag ="ProactiveIndexingWorker"

    companion object {
        const val MAX_PATHS_PER_RUN = 500
        // Below this charge (and not charging) defer: proactive indexing
        // is optional work and must never compete with the user's battery.
        // The enqueue site should ALSO set Constraints
        // (setRequiresBatteryNotLow(true), ideally setRequiresCharging or
        // device-idle); this in-worker check is the second line of defence
        // for work enqueued without constraints.
        const val MIN_BATTERY_PERCENT = 20
        const val MAX_RUN_ATTEMPTS = 3
        const val MAX_BACKLOG_ATTEMPTS = 10
    }

    private fun batteryOk(): Boolean {
        val status = applicationContext.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return true // unknown: do not block forever
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (plugged != 0) return true
        if (level < 0 || scale <= 0) return true
        return level * 100 / scale >= MIN_BATTERY_PERCENT
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Log.d(logTag, "Starting proactive indexing background work.")
        // Read-only indexing/thumbnail work only: this worker must never
        // delete, move, or modify user files in the background.
        if (!batteryOk()) {
            Log.d(logTag, "Battery low and not charging; deferring proactive indexing.")
            // Bounded: a permanently low battery must not wake forever;
            // the next scheduled run will try again from scratch.
            return@withContext if (runAttemptCount >= MAX_RUN_ATTEMPTS) {
                Result.failure()
            } else {
                Result.retry()
            }
        }
        return@withContext try {
            val unindexedPaths = mediaRepository.getUnindexedMediaPaths()

            if (unindexedPaths.isNotEmpty()) {
                // Cap each run so a huge unindexed backlog cannot turn one
                // background job into an unbounded scan/decode burst; the
                // remainder is handled by later runs.
                val batch = unindexedPaths.take(MAX_PATHS_PER_RUN)
                Log.d(logTag, "Found ${unindexedPaths.size} un-indexed media files; processing ${batch.size} this run.")
                thumbnailPrewarmer.prewarm(batch)
                Log.d(logTag, "Pre-warm process initiated for un-indexed files.")
            } else {
                Log.d(logTag, "No un-indexed media found. Work complete.")
            }

            // Backlog beyond one batch: continue via bounded retry
            // (WorkManager backoff) instead of silently waiting for the
            // next periodic schedule; capped so it cannot loop forever.
            if (unindexedPaths.size > MAX_PATHS_PER_RUN &&
                runAttemptCount < MAX_BACKLOG_ATTEMPTS
            ) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Proactive indexing failed (attempt $runAttemptCount) (${e.javaClass.simpleName})")
            // Bounded retries: a permanently failing indexer must not
            // wake the device forever.
            if (runAttemptCount >= MAX_RUN_ATTEMPTS) Result.failure() else Result.retry()
        }
    }
}