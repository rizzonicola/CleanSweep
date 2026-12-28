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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleansweep.R
import com.cleansweep.data.disposizione.TrashItem
import com.cleansweep.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    onNavigateUp: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TrashItem?>(null) }

    val messageText = state.message?.let { message ->
        when (message) {
            is TrashMessage.Restored ->
                stringResource(R.string.bonifica_trash_restored, message.count)
            TrashMessage.RestoreConflict ->
                stringResource(R.string.bonifica_trash_restore_conflict)
            is TrashMessage.RestoreFailed ->
                stringResource(R.string.bonifica_trash_restore_failed, message.count)
            is TrashMessage.Purged -> stringResource(
                R.string.bonifica_trash_purged,
                message.count,
                Formatters.fileSize(message.freedBytes),
            )
            is TrashMessage.PurgeFailed ->
                stringResource(R.string.bonifica_trash_purge_failed, message.count)
        }
    }
    LaunchedEffect(state.messageSeq) {
        if (messageText != null) {
            snackbarHostState.showSnackbar(messageText)
            viewModel.messageShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bonifica_trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.bonifica_back),
                        )
                    }
                },
                actions = {
                    if (state.items.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmEmpty = true },
                            enabled = !state.busy,
                        ) {
                            Text(stringResource(R.string.bonifica_trash_empty_all))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                )
                state.items.isEmpty() -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.bonifica_trash_empty),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.bonifica_trash_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Text(
                            stringResource(
                                R.string.bonifica_trash_summary,
                                state.items.size,
                                Formatters.fileSize(state.totalBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(state.items, key = { it.id.valore }) { item ->
                        TrashRow(
                            item = item,
                            enabled = !state.busy,
                            onRestore = { viewModel.restore(item.id) },
                            onDeleteForever = { confirmDelete = item },
                        )
                    }
                }
            }
            if (state.busy) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.bonifica_trash_empty_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.bonifica_trash_empty_confirm_body,
                        state.items.size,
                        Formatters.fileSize(state.totalBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    viewModel.emptyTrash()
                }) { Text(stringResource(R.string.bonifica_trash_empty_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text(stringResource(R.string.bonifica_cancel))
                }
            },
        )
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.bonifica_trash_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.bonifica_trash_delete_confirm_body,
                        item.nomeFile,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    viewModel.deleteForever(item.id)
                }) { Text(stringResource(R.string.bonifica_trash_delete_forever)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text(stringResource(R.string.bonifica_cancel))
                }
            },
        )
    }
}

@Composable
private fun TrashRow(
    item: TrashItem,
    enabled: Boolean,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val restoreDescription =
        stringResource(R.string.bonifica_trash_restore) + ": " + item.nomeFile
    val deleteDescription =
        stringResource(R.string.bonifica_trash_delete_forever) + ": " + item.nomeFile
    ListItem(
        leadingContent = {
            Icon(
                if (item.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                contentDescription = if (item.isDirectory) {
                    stringResource(R.string.bonifica_folder)
                } else {
                    null
                },
                modifier = Modifier.size(24.dp),
            )
        },
        headlineContent = {
            Text(item.nomeFile, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Column {
                Text(Formatters.fileSize(item.sizeBytes))
                Text(
                    stringResource(
                        R.string.bonifica_trash_deleted_on,
                        Formatters.date(item.eliminatoIlMillis),
                    ),
                )
                if (item.scadeIlMillis > 0) {
                    Text(
                        stringResource(
                            R.string.bonifica_trash_expires_on,
                            Formatters.date(item.scadeIlMillis),
                        ),
                    )
                }
            }
        },
        trailingContent = {
            Row {
                IconButton(
                    onClick = onRestore,
                    enabled = enabled,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = restoreDescription },
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null)
                }
                IconButton(
                    onClick = onDeleteForever,
                    enabled = enabled,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = deleteDescription },
                ) {
                    Icon(
                        Icons.Filled.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
