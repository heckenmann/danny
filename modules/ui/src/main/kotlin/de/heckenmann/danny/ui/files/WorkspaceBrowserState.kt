/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile
import java.util.Locale

/** Snapshot used to refresh the browser from the server-owned workspace. */
internal data class WorkspaceBrowserSnapshot(
    /** Managed workspace files available to the browser. */
    val files: List<WorkspaceFile>,
    /** Workspace-relative directories available to browse. */
    val directories: List<String>,
    /** Active workspace downloads shown by the browser. */
    val downloads: List<WorkspaceDownload>,
)

/** Filters workspace records by free-text query and file category. */
internal fun filterWorkspaceFiles(
    files: List<WorkspaceFile>,
    query: String,
    typeFilter: String,
): List<WorkspaceFile> =
    files.filter { file ->
        val matchesQuery =
            query.isBlank() ||
                file.relativePath.contains(query, ignoreCase = true) ||
                file.originalName.contains(query, ignoreCase = true) ||
                file.sha256?.contains(query, ignoreCase = true) == true
        val matchesType =
            typeFilter == ALL_FILE_TYPES ||
                file.sha256 == null ||
                workspaceFileCategory(file.mimeType) == typeFilter
        matchesQuery && matchesType
    }

internal const val ALL_FILE_TYPES = "__all__"
internal const val CANVAS_FILE_TYPE = "canvas"
internal const val OTHER_FILE_TYPE = "other"

/** Keep the filter menu and presentation-only MIME classification on the same identifiers. */
internal val workspaceFileTypeOptions =
    listOf(
        ALL_FILE_TYPES to "All files",
        "images" to "Images",
        "documents" to "Documents",
        "text" to "Text / code",
        "archives" to "Archives",
        "audio" to "Audio",
        "video" to "Video",
        CANVAS_FILE_TYPE to "Canvas",
        OTHER_FILE_TYPE to "Other",
    )

private fun workspaceFileCategory(mimeType: String): String {
    val mime = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
    return when {
        mime == CANVAS_MIME_TYPE -> CANVAS_FILE_TYPE
        mime.startsWith("image/") -> "images"
        mime.startsWith("audio/") || mime == "application/ogg" -> "audio"
        mime.startsWith("video/") -> "video"
        mime in archiveMimeTypes -> "archives"
        mime.startsWith("text/") || mime in codeMimeTypes || mime.endsWith("+json") || mime.endsWith("+xml") -> "text"
        isDocumentMime(mime) -> "documents"
        else -> OTHER_FILE_TYPE
    }
}

private fun isDocumentMime(mime: String): Boolean =
    mime in documentMimeTypes ||
        mime.startsWith("application/vnd.openxmlformats-officedocument.") ||
        mime.startsWith("application/vnd.oasis.opendocument.")

private val documentMimeTypes =
    setOf("application/pdf", "application/rtf", "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint")

private val codeMimeTypes =
    setOf("application/json", "application/xml", "application/javascript", "application/yaml", "application/x-yaml", "application/sql")

private val archiveMimeTypes =
    setOf(
        "application/zip",
        "application/gzip",
        "application/x-gzip",
        "application/x-tar",
        "application/x-7z-compressed",
        "application/vnd.rar",
        "application/x-rar-compressed",
        "application/x-bzip2",
        "application/x-xz",
        "application/zstd",
        "application/x-compressed-tar",
    )
