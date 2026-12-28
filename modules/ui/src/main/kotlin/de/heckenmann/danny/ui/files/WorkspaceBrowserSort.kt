/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile

/** Supported metadata columns for ordering files in the browser. */
internal enum class WorkspaceSortColumn(
    /** User-facing label in the sort menu. */
    val label: String,
) {
    NAME("Name"),
    SIZE("Size"),
    TYPE("Type"),
    MODIFIED("Modified"),
}

/** A stable ordering choice; folders remain grouped ahead of files. */
internal data class WorkspaceBrowserSort(
    /** Metadata column used to order regular files. */
    val column: WorkspaceSortColumn = WorkspaceSortColumn.NAME,
    /** Whether to reverse the selected column's order. */
    val descending: Boolean = false,
) {
    /** Folder metadata is limited to the name; sort it naturally within the folder group. */
    val directories: Comparator<WorkspaceDirectoryEntry>
        get() {
            val names = compareBy(workspaceNaturalNameOrder, WorkspaceDirectoryEntry::name)
            return if (column == WorkspaceSortColumn.NAME && descending) names.reversed() else names
        }

    /** Stable order for file rows, with natural filenames as the secondary key. */
    val files: Comparator<WorkspaceFile>
        get() {
            val names =
                compareBy<WorkspaceFile, String>(workspaceNaturalNameOrder) {
                    it.relativePath.replace('\\', '/').substringAfterLast('/')
                }
            val key =
                when (column) {
                    WorkspaceSortColumn.NAME -> names
                    WorkspaceSortColumn.SIZE -> compareBy(WorkspaceFile::sizeBytes)
                    WorkspaceSortColumn.TYPE -> compareBy { it.mimeType.lowercase() }
                    WorkspaceSortColumn.MODIFIED -> compareBy { workspaceFileTimestamp(it.modifiedAt) }
                }
            val ordered = if (descending) key.reversed() else key
            return ordered.then(names).thenBy(WorkspaceFile::id)
        }

    /** Choosing the active column toggles its direction; a new column starts ascending. */
    fun select(next: WorkspaceSortColumn): WorkspaceBrowserSort =
        if (column == next) copy(descending = !descending) else WorkspaceBrowserSort(next)
}
