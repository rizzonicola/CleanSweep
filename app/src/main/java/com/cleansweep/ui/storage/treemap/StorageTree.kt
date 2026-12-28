/*
 * CleanSweep (fork)
 * Copyright (c) 2026 Nicola Rizzo and contributors
 *
 * Storage treemap, rewritten for this fork. The idea of a read-only
 * squarified treemap for storage analysis comes from Cleanify
 * (mini-page/Cleanify, GPL-3.0-or-later), whose own engine credits the
 * Quarry app (Apache License 2.0, Tanvir). No Cleanify or Quarry code
 * is copied here.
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
 * One measured file, as reported by whatever scanned the storage.
 *
 * [path] is an opaque display/identity string for this package: it is only
 * split on `'/'` to rebuild the folder hierarchy, never opened, resolved or
 * checked against the filesystem. Scanning, permissions and any later
 * destructive action stay with the caller and the disposition gateway.
 */
data class StorageEntry(
    val path: String,
    val sizeBytes: Long,
    val group: String? = null,
)

/**
 * A folder (or the synthetic root) with aggregated sizes.
 *
 * @property name last path segment; empty for the root.
 * @property path full path of this node; empty for the root.
 * @property sizeBytes total size of this node including all descendants.
 * @property fileCount number of entries at or below this node.
 * @property children direct child folders, largest first.
 * @property files entries directly inside this folder, largest first.
 */
data class StorageNode(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val fileCount: Int,
    val children: List<StorageNode>,
    val files: List<StorageEntry>,
) {
    val isLeafFolder: Boolean get() = children.isEmpty()

    /**
     * Treemap items for one drill-down level: child folders (with their
     * aggregated totals) plus the files sitting directly in this folder.
     * Feed the result to [TreemapEngine.layout]; tapping a folder cell is
     * how the UI descends, using [childNamed] or [findByPath].
     */
    fun levelItems(): List<TreemapItem> {
        val folderItems = children.map { child ->
            TreemapItem(id = child.path, label = child.name, sizeBytes = child.sizeBytes)
        }
        val fileItems = files.map { file ->
            TreemapItem(
                id = file.path,
                label = file.path.substringAfterLast('/'),
                sizeBytes = file.sizeBytes,
                group = file.group,
            )
        }
        return folderItems + fileItems
    }

    fun childNamed(name: String): StorageNode? = children.firstOrNull { it.name == name }

    /** Node at [targetPath] below (or equal to) this node, if it exists. */
    fun findByPath(targetPath: String): StorageNode? {
        if (targetPath == path) return this
        for (child in children) {
            if (targetPath == child.path || targetPath.startsWith(child.path + "/")) {
                return child.findByPath(targetPath)
            }
        }
        return null
    }
}

/**
 * Builds a [StorageNode] hierarchy from flat [StorageEntry] measurements.
 *
 * Pure and defensive: entries with non-positive sizes or blank paths are
 * dropped, duplicate paths are summed into one entry, and `.` / `..`
 * segments are treated as plain names (they are never resolved, because
 * nothing here touches the filesystem). Input order does not matter; every
 * level comes out sorted largest-first for stable rendering.
 */
object StorageTree {

    fun build(entries: List<StorageEntry>): StorageNode {
        val cleaned = LinkedHashMap<String, StorageEntry>()
        for (entry in entries) {
            val path = entry.path.trim().trim('/')
            if (path.isEmpty() || entry.sizeBytes <= 0L) continue
            val existing = cleaned[path]
            cleaned[path] = if (existing == null) {
                entry.copy(path = path)
            } else {
                existing.copy(sizeBytes = existing.sizeBytes + entry.sizeBytes)
            }
        }
        return buildNode(name = "", path = "", entries = cleaned.values.toList())
    }

    private fun buildNode(name: String, path: String, entries: List<StorageEntry>): StorageNode {
        val directFiles = ArrayList<StorageEntry>()
        val byChild = LinkedHashMap<String, MutableList<StorageEntry>>()

        for (entry in entries) {
            val relative = if (path.isEmpty()) entry.path else entry.path.removePrefix("$path/")
            val slash = relative.indexOf('/')
            if (slash < 0) {
                directFiles.add(entry)
            } else {
                val childName = relative.substring(0, slash)
                byChild.getOrPut(childName) { ArrayList() }.add(entry)
            }
        }

        val children = byChild.map { (childName, childEntries) ->
            val childPath = if (path.isEmpty()) childName else "$path/$childName"
            buildNode(name = childName, path = childPath, entries = childEntries)
        }.sortedByDescending { it.sizeBytes }

        return StorageNode(
            name = name,
            path = path,
            sizeBytes = entries.sumOf { it.sizeBytes },
            fileCount = entries.size,
            children = children,
            files = directFiles.sortedByDescending { it.sizeBytes },
        )
    }
}
