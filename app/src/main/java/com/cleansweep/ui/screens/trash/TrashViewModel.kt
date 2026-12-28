/*
 * CleanSweep (fork)
 * Copyright (c) 2026 Nicola Rizzo and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 */

package com.cleansweep.ui.screens.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.data.disposizione.AmbitoPurge
import com.cleansweep.data.disposizione.DisposizioneFile
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.PolicyCollisione
import com.cleansweep.data.disposizione.TrashId
import com.cleansweep.data.disposizione.TrashItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface TrashMessage {
    data class Restored(val count: Int) : TrashMessage
    data object RestoreConflict : TrashMessage
    data class RestoreFailed(val count: Int) : TrashMessage
    data class Purged(val count: Int, val freedBytes: Long) : TrashMessage
    data class PurgeFailed(val count: Int) : TrashMessage
}

data class TrashUiState(
    val items: List<TrashItem> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val message: TrashMessage? = null,
    /** Monotonic: identical consecutive messages still re-trigger the snackbar. */
    val messageSeq: Long = 0L,
) {
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
}

/**
 * Trash screen state. All destructive work goes through [DisposizioneFile]:
 * restore never overwrites (collision keeps the entry in trash) and purge
 * only happens after the explicit confirmation dialog in the UI.
 */
@HiltViewModel
class TrashViewModel @Inject constructor(
    impl: DisposizioneFileImpl,
) : ViewModel() {

    private val disposizione: DisposizioneFile = impl

    private val _uiState = MutableStateFlow(TrashUiState())
    private var refreshGeneration = 0L
    private var refreshJob: kotlinx.coroutines.Job? = null
    val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            disposizione.osservaCestino()
                .catch { e ->
                    if (e is CancellationException) throw e
                    _uiState.update { it.copy(loading = false) }
                }
                .collect { items ->
                    // Initial snapshot must not overwrite a post-mutation list.
                    if (refreshGeneration == 0L) {
                        _uiState.update {
                            it.copy(
                                items = items.sortedByDescending { item -> item.eliminatoIlMillis },
                                loading = false,
                            )
                        }
                    }
                }
        }
    }

    fun restore(id: TrashId) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val esiti = disposizione.ripristina(listOf(id), PolicyCollisione.RIFIUTA)
                val message = when {
                    esiti.any { it is Esito.Fatto } -> TrashMessage.Restored(1)
                    esiti.any { it is Esito.Conflitto } -> TrashMessage.RestoreConflict
                    else -> TrashMessage.RestoreFailed(1)
                }
                _uiState.update { it.copy(busy = false, message = message, messageSeq = it.messageSeq + 1) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(busy = false, message = TrashMessage.RestoreFailed(1), messageSeq = it.messageSeq + 1) }
            }
        }
    }

    fun deleteForever(id: TrashId) = purge(AmbitoPurge.Selezionati(listOf(id)))

    fun emptyTrash() = purge(AmbitoPurge.Tutto)

    private fun purge(ambito: AmbitoPurge) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val report = disposizione.svuota(ambito)
                val message = if (report.falliti.isEmpty()) {
                    TrashMessage.Purged(report.rimossi, report.byteLiberati)
                } else {
                    TrashMessage.PurgeFailed(report.falliti.size)
                }
                _uiState.update { it.copy(busy = false, message = message, messageSeq = it.messageSeq + 1) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(busy = false, message = TrashMessage.PurgeFailed(1), messageSeq = it.messageSeq + 1) }
            }
        }
    }

    /** osservaCestino is a snapshot flow: re-collect once after a mutation. */
    private fun refresh() {
        val generation = ++refreshGeneration
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                disposizione.osservaCestino().collect { items ->
                    // Stale snapshot (superseded refresh) must not
                    // resurrect purged items.
                    if (generation == refreshGeneration) {
                        _uiState.update {
                            it.copy(items = items.sortedByDescending { item -> item.eliminatoIlMillis })
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last known list; the message already reported the outcome.
            }
        }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }
}
