/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile

/** One browser row, keyed by transfer identity or managed path. */
internal data class WorkspaceTransferRow(
    /** Canonical workspace-relative destination shared by metadata and active downloads. */
    val path: String,
    /** File metadata, if the destination currently has a registered file. */
    val file: WorkspaceFile?,
    /** Active download, which replaces file actions until it leaves the active list. */
    val downloadId: String?,
    /** Optional size for ordering; live progress is resolved separately by ID. */
    val totalBytes: Long? = null,
) {
    /** Stable lazy list and selection identity. */
    val key get() = downloadId?.let { "download:$it" } ?: workspaceFileSelectionKey(path)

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
    val active = downloads.groupBy { it.relativePath.replace('\\', '/') }
    val names = compareBy(workspaceNaturalNameOrder, WorkspaceTransferRow::name)
    val primary =
        when (sort.column) {
            WorkspaceSortColumn.NAME -> names
            WorkspaceSortColumn.SIZE -> compareBy { it.totalBytes ?: it.file?.sizeBytes }
            WorkspaceSortColumn.TYPE -> compareBy { it.file?.mimeType?.lowercase() }
            WorkspaceSortColumn.MODIFIED -> compareBy { it.file?.let { file -> workspaceFileTimestamp(file.modifiedAt) } }
        }
    val order = (if (sort.descending) primary.reversed() else primary).then(names).thenBy(WorkspaceTransferRow::path)
    return buildList {
        registered.forEach { (path, file) -> if (path !in active) add(WorkspaceTransferRow(path, file, null)) }
        active.forEach { (path, jobs) ->
            jobs.forEachIndexed { index, job ->
                add(
                    WorkspaceTransferRow(
                        path,
                        if (index == 0) registered[path] else null,
                        job.id,
                        job.totalBytes,
                    ),
                )
            }
        }
    }.sortedWith(order)
}
