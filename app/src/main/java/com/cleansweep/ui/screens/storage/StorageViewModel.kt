/*
 * CleanSweep (fork)
 * Copyright (c) 2026 Nicola Rizzo and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 */

package com.cleansweep.ui.screens.storage

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.ui.storage.treemap.StorageEntry
import com.cleansweep.ui.storage.treemap.StorageNode
import com.cleansweep.ui.storage.treemap.StorageTree
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import javax.inject.Inject

data class StorageUiState(
    val loading: Boolean = true,
    val root: StorageNode? = null,
    /** Breadcrumb of folder paths from root ("" = root) to the current level. */
    val pathStack: List<String> = listOf(""),
    val truncated: Boolean = false,
    /** Scan failed: distinct from a genuinely empty storage. */
    val error: Boolean = false,
) {
    val current: StorageNode?
        get() = root?.let { node ->
            val target = pathStack.lastOrNull().orEmpty()
            if (target.isEmpty()) node else node.findByPath(target) ?: node
        }
}

/**
 * Read-only storage measurement for the treemap/list screen.
 *
 * Safety caps: at most [MAX_ENTRIES] files, [MAX_DEPTH] levels, symlinked
 * directories are never followed, and the trash directory is excluded so
 * already-removed files do not inflate the totals. Nothing here moves or
 * deletes; the screen has no destructive action at all.
 */
@HiltViewModel
class StorageViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageUiState())
    val uiState: StateFlow<StorageUiState> = _uiState.asStateFlow()

    init {
        scan()
    }

    fun scan() {
        if (_uiState.value.loading && _uiState.value.root != null) return
        _uiState.update { it.copy(loading = true, error = false) }
        viewModelScope.launch {
            try {
                val (root, truncated) = withContext(Dispatchers.IO) { measure() }
                _uiState.update {
                    it.copy(
                        loading = false,
                        root = root,
                        pathStack = listOf(""),
                        truncated = truncated,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(loading = false, root = null, error = true, truncated = false) }
            }
        }
    }

    fun openFolder(path: String) {
        val current = _uiState.value.current ?: return
        if (current.children.none { it.path == path }) return
        _uiState.update { it.copy(pathStack = it.pathStack + path) }
    }

    fun goUp() {
        _uiState.update {
            if (it.pathStack.size > 1) it.copy(pathStack = it.pathStack.dropLast(1)) else it
        }
    }

    fun goToLevel(index: Int) {
        _uiState.update {
            if (index in it.pathStack.indices) {
                it.copy(pathStack = it.pathStack.take(index + 1))
            } else {
                it
            }
        }
    }

    private suspend fun measure(): Pair<StorageNode, Boolean> {
        val entries = ArrayList<StorageEntry>()
        var truncated = false
        val roots = DisposizioneFileImpl.radiciStorage(context)
            .filter { it.path != context.cacheDir.path }
            .filter { it.isDirectory }
        for (rootDir in roots) {
            val label = rootDir.name.ifBlank { "storage" }
            // Iterative walk: (directory, depth, relative prefix)
            val stack = ArrayDeque<Triple<File, Int, String>>()
            stack.addLast(Triple(rootDir, 0, label))
            while (stack.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val (dir, depth, prefix) = stack.removeLast()
                val children = try {
                    dir.listFiles()
                } catch (e: SecurityException) {
                    null
                }
                if (children == null) {
                    truncated = true // unreadable directory: totals are partial
                    continue
                }
                for (child in children) {
                    if (entries.size >= MAX_ENTRIES) {
                        truncated = true
                        break
                    }
                    if (child.name == DisposizioneFileImpl.NOME_TRASH_DIR) continue
                    val isSymlink = runCatching {
                        Files.isSymbolicLink(child.toPath())
                    }.getOrDefault(false)
                    if (child.isDirectory) {
                        when {
                            isSymlink -> truncated = true // not followed: partial
                            depth < MAX_DEPTH ->
                                stack.addLast(Triple(child, depth + 1, "$prefix/${child.name}"))
                            else -> truncated = true // depth cap: partial
                        }
                    } else if (child.isFile) {
                        // Zero-byte files add an entry too: file counts
                        // stay honest even though bytes do not change.
                        entries.add(StorageEntry("$prefix/${child.name}", child.length()))
                    } else {
                        truncated = true // special file: not measured
                    }
                }
                if (truncated) break
            }
            if (truncated) break
        }
        return StorageTree.build(entries) to truncated
    }

    private companion object {
        const val MAX_ENTRIES = 60_000
        const val MAX_DEPTH = 12
    }
}
