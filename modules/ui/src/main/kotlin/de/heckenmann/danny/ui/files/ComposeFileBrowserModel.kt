/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile

/** One direct child directory in the current workspace-browser location. */
internal data class WorkspaceDirectoryEntry(
    /** Display name of the direct child directory. */
    val name: String,
    /** Workspace-relative path used to open the directory. */
    val relativePath: String,
)

/** Files and directories directly visible in one browser location. */
internal data class WorkspaceBrowserListing(
    /** Direct child directories in deterministic display order. */
    val directories: List<WorkspaceDirectoryEntry>,
    /** Direct child files in deterministic display order. */
    val files: List<WorkspaceFile>,
)

/** Filters dot-prefixed entries using relative paths from the workspace snapshot. */
internal fun <T> workspaceVisiblePaths(
    entries: List<T>,
    showDotFiles: Boolean,
    path: (T) -> String,
): List<T> =
    if (showDotFiles) {
        entries
    } else {
        entries.filterNot { entry -> path(entry).replace('\\', '/').split('/').any { it.startsWith('.') } }
    }

/** Filters direct children or searches all known folder paths without reading the filesystem. */
internal fun WorkspaceBrowserListing.matchingDirectories(
    query: String,
    recursive: Boolean,
    workspaceDirectories: List<String>,
    sort: WorkspaceBrowserSort = WorkspaceBrowserSort(),
): WorkspaceBrowserListing {
    val needle = query.trim()
    if (needle.isEmpty()) return this
    val matches =
        if (recursive) {
            workspaceDirectories
                .filter { it.contains(needle, ignoreCase = true) }
                .map {
                    WorkspaceDirectoryEntry(it, it)
                }.sortedWith(sort.directories)
        } else {
            directories.filter { it.name.contains(needle, ignoreCase = true) }
        }
    return copy(directories = matches)
}

/** Builds a deterministic browser listing from flat managed workspace records. */
internal fun browseWorkspaceFiles(
    files: List<WorkspaceFile>,
    directory: String,
    workspaceDirectories: List<String> = emptyList(),
    sort: WorkspaceBrowserSort = WorkspaceBrowserSort(),
): WorkspaceBrowserListing {
    val normalizedDirectories = workspaceDirectories.map { it.replace('\\', '/') }.toSet()
    val prefix = directory.trim('/').let { if (it.isBlank()) "" else "$it/" }
    val directories =
        (files.map(WorkspaceFile::relativePath) + normalizedDirectories)
            .mapNotNull { path ->
                val normalized = path.replace('\\', '/')
                val remainder = normalized.removePrefix(prefix)
                if (remainder == normalized && prefix.isNotEmpty()) return@mapNotNull null
                val child = remainder.substringBefore('/')
                val isDirectDirectory =
                    normalized in normalizedDirectories &&
                        remainder.isNotBlank() &&
                        '/' !in remainder
                if (child.isBlank() || ('/' !in remainder && !isDirectDirectory)) {
                    null
                } else {
                    WorkspaceDirectoryEntry(
                        child,
                        "$prefix$child".trim('/'),
                    )
                }
            }.distinctBy(WorkspaceDirectoryEntry::relativePath)
            .sortedWith(sort.directories)
    val directFiles =
        files
            .filter { file ->
                val normalized = file.relativePath.replace('\\', '/')
                normalized.startsWith(prefix) && '/' !in normalized.removePrefix(prefix)
            }.sortedWith(sort.files)
    return WorkspaceBrowserListing(directories, directFiles)
}
