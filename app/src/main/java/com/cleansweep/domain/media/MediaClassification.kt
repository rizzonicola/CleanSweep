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

package com.cleansweep.domain.media

import java.util.Locale

/**
 * Pure classification gate for rows/files that claim to be media.
 *
 * MediaStore derives MEDIA_TYPE from the extension/MIME mapping, so a
 * TypeScript source file (`constants.ts`) is indexed as `video/mp2t`
 * (MPEG transport stream) and would otherwise enter month sessions as
 * a deletable "video". This gate runs on metadata already in hand
 * (name, MIME, dimensions) — no per-file I/O on library loads.
 *
 * Rules, in order:
 * 1. Known source/code/text/document/archive extensions never pass,
 *    whatever MediaStore claims.
 * 2. Ambiguous transport-stream extensions (`.ts`, `.mts`: TypeScript
 *    module vs MPEG-TS/AVCHD video) pass only with positive media
 *    evidence: video type plus real dimensions or duration.
 * 3. Known image/video extensions pass and decide the kind, even if
 *    MediaStore's type/MIME is missing or contradictory.
 * 4. Unknown or missing extensions pass only on a specific image or
 *    video MIME type; `video/mp2t` still needs evidence (rule 2).
 */
object MediaClassification {

    enum class Kind { IMAGE, VIDEO }

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "heics",
        "avif", "tif", "tiff", "svg", "ico", "jp2", "j2k", "jxl",
        "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef", "srw"
    )

    private val videoExtensions = setOf(
        "mp4", "m4v", "webm", "mkv", "3gp", "3gpp", "mov", "avi", "mpg",
        "mpeg", "wmv", "flv", "m2ts", "vob", "asf", "ogv", "f4v", "divx",
        "rm", "rmvb"
    )

    /** TypeScript module or MPEG transport stream: evidence decides. */
    private val ambiguousExtensions = setOf("ts", "mts")

    private val nonMediaExtensions = setOf(
        // TypeScript / JavaScript and other source code
        "tsx", "cts", "mjs", "cjs", "js", "jsx", "java", "kt", "kts",
        "scala", "groovy", "gradle", "py", "pyw", "rb", "php", "pl", "pm",
        "sh", "bash", "zsh", "fish", "ps1", "bat", "cmd", "c", "h", "cpp",
        "cxx", "cc", "hpp", "hh", "cs", "fs", "fsx", "go", "rs", "swift",
        "m", "mm", "dart", "lua", "r", "jl", "sql", "vue", "svelte",
        "asm", "s", "d", "ex", "exs", "erl", "hrl", "clj", "cljs", "hs",
        "ml", "mli", "nim", "zig", "v", "pas", "for", "f90", "cob",
        // Markup, config and data
        "html", "htm", "xhtml", "xml", "xsl", "xsd", "css", "scss",
        "sass", "less", "json", "json5", "jsonc", "yaml", "yml", "toml",
        "ini", "cfg", "conf", "config", "properties", "env", "csv", "tsv",
        "plist", "reg", "inf", "desktop", "service", "socket", "timer",
        // Text and documents
        "txt", "text", "md", "markdown", "rst", "log", "pdf", "doc",
        "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf",
        "epub", "mobi", "azw", "azw3", "tex", "bib", "org", "adoc",
        // Archives, packages, binaries and build artefacts
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "lz4",
        "apk", "aab", "ipa", "exe", "msi", "dmg", "pkg", "deb", "rpm",
        "dll", "so", "dylib", "bin", "dat", "db", "sqlite", "sqlite3",
        "class", "jar", "war", "o", "obj", "a", "lib", "pyc", "wasm",
        "lock", "map", "tsbuildinfo", "dex", "odex", "vdex", "art",
        // Audio and fonts are media, but not CleanSweep photo/video media
        "mp3", "aac", "ogg", "oga", "opus", "flac", "wav", "m4a", "wma",
        "mid", "midi", "amr", "awb", "ttf", "otf", "woff", "woff2", "eot"
    )

    /**
     * Classifies one MediaStore row (or cached ref). Returns the media
     * kind to use, or null when the row must not enter any media list.
     * [durationMs] is 0 when the provider does not supply it.
     */
    fun classify(
        path: String,
        displayName: String?,
        mimeType: String?,
        mediaStoreIsVideo: Boolean,
        width: Int,
        height: Int,
        durationMs: Long = 0L
    ): Kind? {
        val extension = extensionOf(displayName) ?: extensionOf(path)
        val mime = normalizeMime(mimeType)
        val hasEvidence = (width > 0 && height > 0) || durationMs > 0L

        return when {
            extension in nonMediaExtensions -> null
            extension in ambiguousExtensions ->
                if (mediaStoreIsVideo && hasEvidence && isVideoMimeOrUnknown(mime)) {
                    Kind.VIDEO
                } else {
                    null
                }
            extension in imageExtensions -> Kind.IMAGE
            extension in videoExtensions -> Kind.VIDEO
            mime == null -> null
            mime.startsWith("image/") ->
                if (mime == "image/*") null else Kind.IMAGE
            mime.startsWith("video/") -> when {
                mime == "video/*" -> null
                // Transport-stream MIME on an unknown extension is the
                // same ambiguity as .ts: demand evidence.
                mime == "video/mp2t" && !hasEvidence -> null
                else -> Kind.VIDEO
            }
            else -> null
        }
    }

    /** Filesystem scan gate: known media extensions only, no sniffing. */
    fun isSupportedFileName(name: String): Boolean {
        val extension = extensionOf(name) ?: return false
        return extension in imageExtensions || extension in videoExtensions
    }

    fun isVideoFileName(name: String): Boolean =
        extensionOf(name) in videoExtensions

    fun isAmbiguousFileName(name: String): Boolean =
        extensionOf(name) in ambiguousExtensions

    /**
     * Path-only gate for MediaStore known-path sets, where no other
     * columns are projected: drop known non-media and ambiguous names;
     * everything else may be genuine media.
     */
    fun isPotentiallyMediaPath(path: String): Boolean {
        val extension = extensionOf(path) ?: return true
        return extension !in nonMediaExtensions &&
            extension !in ambiguousExtensions
    }

    private fun isVideoMimeOrUnknown(mime: String?): Boolean =
        mime == null || mime == "application/octet-stream" ||
            mime.startsWith("video/")

    private fun normalizeMime(mimeType: String?): String? =
        mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }

    private fun extensionOf(name: String?): String? {
        if (name.isNullOrBlank()) return null
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot < 0 || dot == base.length - 1) return null
        // A leading dot is a hidden file, not an extension separator,
        // unless the whole suffix is a known/ambiguous extension
        // (a file literally named ".ts" is still ambiguous).
        val extension = base.substring(dot + 1).lowercase(Locale.ROOT)
        if (dot == 0 && extension !in imageExtensions &&
            extension !in videoExtensions &&
            extension !in ambiguousExtensions &&
            extension !in nonMediaExtensions
        ) {
            return null
        }
        return extension
    }
}
