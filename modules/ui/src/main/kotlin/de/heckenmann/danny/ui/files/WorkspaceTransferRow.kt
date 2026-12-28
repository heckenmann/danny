/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile

/** One browser row, keyed by its destination throughout a download's lifetime. */
internal data class WorkspaceTransferRow(
    /** Canonical workspace-relative destination shared by metadata and active downloads. */
    val path: String,
    /** File metadata, if the destination currently has a registered file. */
    val file: WorkspaceFile?,
    /** Active download, which replaces file actions until it leaves the active list. */
    val download: WorkspaceDownload?,
) {
    /** Basename used for sorting independently of the transfer state. */
    val name: String get() = path.substringAfterLast('/')
}

/** Combines pending transfers and registered files without rendering one destination twice. */
internal fun workspaceTransferRows(
    files: List<WorkspaceFile>,
    downloads: List<WorkspaceDownload>,
    sort: WorkspaceBrowserSort,
): List<WorkspaceTransferRow> {
    val registered = files.associateBy { it.relativePath.replace('\\', '/') }
    val active = downloads.associateBy { it.relativePath.replace('\\', '/') }
    val names = compareBy(workspaceNaturalNameOrder, WorkspaceTransferRow::name)
    val primary =
        when (sort.column) {
            WorkspaceSortColumn.NAME -> names
            WorkspaceSortColumn.SIZE -> compareBy { it.download?.totalBytes ?: it.file?.sizeBytes }
            WorkspaceSortColumn.TYPE -> compareBy { it.file?.mimeType?.lowercase() }
            WorkspaceSortColumn.MODIFIED -> compareBy { it.file?.let { file -> workspaceFileTimestamp(file.modifiedAt) } }
        }
    val order = (if (sort.descending) primary.reversed() else primary).then(names).thenBy(WorkspaceTransferRow::path)
    return (registered.keys + active.keys).map { WorkspaceTransferRow(it, registered[it], active[it]) }.sortedWith(order)
}
