/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile

/** Snapshot used to refresh the browser from the server-owned workspace. */
internal data class WorkspaceBrowserSnapshot(
    /** Managed workspace files available to the browser. */
    val files: List<WorkspaceFile>,
    /** Workspace-relative directories available to browse. */
    val directories: List<String>,
    /** Active workspace downloads shown by the browser. */
    val downloads: List<WorkspaceDownload>,
)

/** Searches the current workspace snapshot by path, name, or digest. */
internal fun filterWorkspaceFiles(
    files: List<WorkspaceFile>,
    query: String,
): List<WorkspaceFile> {
    val needle = query.trim()
    if (needle.isEmpty()) return files
    return files.filter { file ->
        file.relativePath.contains(needle, ignoreCase = true) ||
            file.originalName.contains(needle, ignoreCase = true) ||
            file.sha256?.contains(needle, ignoreCase = true) == true
    }
}
