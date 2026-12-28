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

import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * Canonical path containment, the guard every destructive or move
 * operation should pass before touching the filesystem.
 *
 * Segment-aware ("/storage/DCIM" does not contain "/storage/DCIMBackup"),
 * resolves "." / ".." and symlinks through [File.getCanonicalFile], and
 * fails closed: any IO error while canonicalising means "not contained".
 */
object PathContainment {

    /**
     * True when [candidate] is [root] itself (only if [allowRoot]) or a
     * descendant of it after canonicalisation. Symlinks pointing outside
     * [root] are rejected because the canonical target is what is compared.
     */
    fun isWithin(root: File, candidate: File, allowRoot: Boolean = false): Boolean {
        val canonicalRoot = canonicalOrNull(root) ?: return false
        val canonicalCandidate = canonicalOrNull(candidate) ?: return false
        if (canonicalCandidate == canonicalRoot) return allowRoot
        val rootPath = canonicalRoot.path
        val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
        return canonicalCandidate.path.startsWith(prefix)
    }

    /** String-path overload for the many call sites that carry raw paths. */
    fun isWithin(rootPath: String, candidatePath: String, allowRoot: Boolean = false): Boolean =
        isWithin(File(rootPath), File(candidatePath), allowRoot)

    /** Alias with the P0-test name: strictly inside, root itself excluded. */
    fun isInside(root: File, candidate: File): Boolean = isWithin(root, candidate)

    /** String-path overload of [isInside]. */
    fun isInside(rootPath: String, candidatePath: String): Boolean =
        isWithin(rootPath, candidatePath)

    /**
     * Resolves [relativeName] inside [root], or returns null when the name
     * would escape it ("../x", absolute paths, symlink hops). Use for
     * folder creation, restore destinations and imported names.
     * The result is canonical, so equality checks against canonical
     * expectations hold even when [root] itself contains symlinks.
     */
    fun resolveInside(root: File, relativeName: String): File? {
        if (relativeName.isBlank()) return null
        if (File(relativeName).isAbsolute) return null
        val resolved = File(root, relativeName)
        if (!isWithin(root, resolved)) return null
        return canonicalOrNull(resolved)
    }

    /** Alias kept for existing call sites; same contract as [resolveInside]. */
    fun resolveWithin(root: File, relativeName: String): File? =
        resolveInside(root, relativeName)

    private fun canonicalOrNull(file: File): File? =
        try {
            file.canonicalFile
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
