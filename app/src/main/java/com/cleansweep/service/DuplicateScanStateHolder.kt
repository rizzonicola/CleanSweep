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

package com.cleansweep.service

import com.cleansweep.domain.model.ScanResultGroup
import com.cleansweep.domain.repository.ScanScopeType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

enum class BackgroundScanState {
    Idle,
    Scanning,
    Complete,
    Cancelled,
    Error
}

data class DuplicateScanState(
    val scanState: BackgroundScanState = BackgroundScanState.Idle,
    val progress: Float = 0f,
    val progressPhase: String? = null,
    val shouldShowResultsDuringScan: Boolean = false,
    val results: List<ScanResultGroup> = emptyList(),
    val unscannableFiles: List<String> = emptyList(),
    val errorMessage: String? = null,
    // Metadata for the completed scan
    val timestamp: Long? = null,
    val scanScopeType: ScanScopeType? = null,
    // Monotonic scan generation. Every setScanning() starts a new
    // generation; updates carrying an older generation are dropped so a
    // stale/cancelled scan job can never overwrite a newer scan's state,
    // progress, or final notification.
    val generation: Long = 0L
)

@Singleton
class DuplicateScanStateHolder @Inject constructor() {

    private val _state = MutableStateFlow(DuplicateScanState())
    val state = _state.asStateFlow()

    /** Starts a new generation and returns it. */
    fun setScanning(initialPhase: String, shouldShowResultsDuringScan: Boolean): Long {
        val next = _state.value.generation + 1
        _state.value = DuplicateScanState(
            scanState = BackgroundScanState.Scanning,
            progressPhase = initialPhase,
            shouldShowResultsDuringScan = shouldShowResultsDuringScan,
            generation = next
        )
        return next
    }

    private fun isCurrent(generation: Long?): Boolean =
        generation == null || generation == _state.value.generation

    fun setProgress(progress: Float, phase: String, generation: Long? = null) {
        if (!isCurrent(generation)) return
        _state.update {
            if (generation != null && it.generation != generation) it else it.copy(
                progress = progress.coerceIn(0f, 1f),
                progressPhase = phase
            )
        }
    }

    fun setComplete(
        results: List<ScanResultGroup>,
        unscannableFiles: List<String>,
        timestamp: Long,
        scanScopeType: ScanScopeType,
        generation: Long? = null
    ) {
        if (!isCurrent(generation)) return
        _state.value = DuplicateScanState(
            scanState = BackgroundScanState.Complete,
            progress = 1f,
            progressPhase = "Complete",
            results = results,
            unscannableFiles = unscannableFiles,
            timestamp = timestamp,
            scanScopeType = scanScopeType,
            generation = _state.value.generation
        )
    }

    fun setCancelled(generation: Long? = null) {
        if (!isCurrent(generation)) return
        _state.update {
            it.copy(
                scanState = BackgroundScanState.Cancelled,
                progress = 0f,
                progressPhase = null,
                unscannableFiles = emptyList()
            )
        }
    }

    fun setError(message: String, generation: Long? = null) {
        if (!isCurrent(generation)) return
        _state.value = DuplicateScanState(
            scanState = BackgroundScanState.Error,
            errorMessage = message,
            progressPhase = "Error",
            generation = _state.value.generation
        )
    }

    fun reset() {
        // Keep generation monotonic across resets so in-flight stale jobs
        // stay stale instead of colliding with a fresh generation 0.
        _state.value = DuplicateScanState(generation = _state.value.generation + 1)
    }
}
