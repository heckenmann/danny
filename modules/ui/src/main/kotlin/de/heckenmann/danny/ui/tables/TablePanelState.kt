/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableView

/** Keeps the one open table and its unsaved draft alive while the workspace hides or shows the panel. */
internal class TablePanelState {
    var saved by mutableStateOf<WorkspaceTableView?>(null)
        private set
    var draft by mutableStateOf<WorkspaceTableContent?>(null)
        private set
    var remoteChange by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
    var gridSession by mutableStateOf(0)
        private set
    var status by mutableStateOf("")
    val dirty: Boolean get() = draft != saved?.content

    fun newTable(format: WorkspaceTableFormat = WorkspaceTableFormat.DANNY) {
        gridSession++
        saved = null
        draft =
            if (format == WorkspaceTableFormat.ODS) {
                WorkspaceTableContent(
                    "Untitled spreadsheet",
                    listOf(WorkspaceTableColumn("A", null), WorkspaceTableColumn("B", null)),
                    listOf(listOf("", ""), listOf("", "")),
                    WorkspaceTableFormat.ODS,
                )
            } else {
                WorkspaceTableContent("Untitled table", emptyList(), emptyList())
            }
        remoteChange = false
        status = ""
    }

    fun open(
        value: WorkspaceTableView,
        keepGrid: Boolean = false,
    ) {
        if (!keepGrid) gridSession++
        saved = value
        draft = value.content
        remoteChange = false
        status = ""
    }

    /** Clears the selection only after the backend deleted this exact visible saved table. */
    fun clearDeleted(value: WorkspaceTableView) {
        if (saved != value || dirty) return
        gridSession++
        saved = null
        draft = null
        remoteChange = false
        status = "Table deleted."
    }

    fun removedExternally(observed: WorkspaceTableView) {
        if (saved !== observed || busy) return
        if (!dirty) return clearDeleted(observed)
        saved = null
        remoteChange = false
        status = "This table was deleted elsewhere. Save your draft as a new document."
    }

    /** Updates only the requested table; dirty drafts stay intact and are visibly marked as stale. */
    fun refresh(
        observed: WorkspaceTableView,
        value: WorkspaceTableView,
    ) {
        if (saved != observed || value.id != observed.id || value.revision == observed.revision) return
        if (dirty || busy) remoteChange = true else open(value)
    }

    /** Applies a complete column permutation to headers and all rows as one draft edit. */
    fun applyColumnOrder(
        expected: WorkspaceTableContent,
        order: List<Int>,
    ) {
        if (busy || draft != expected || order == expected.columns.indices.toList()) return
        if (order.size != expected.columns.size || order.toSet() != expected.columns.indices.toSet()) return
        draft = expected.copy(columns = order.map(expected.columns::get), rows = expected.rows.map { row -> order.map(row::get) })
        gridSession++
    }

    /** Removes the chosen source row only if the grid still shows this exact draft. */
    fun removeRow(
        expected: WorkspaceTableContent,
        row: Int,
    ) {
        if (busy || draft != expected || row !in expected.rows.indices) return
        draft = expected.copy(rows = expected.rows.filterIndexed { index, _ -> index != row })
        gridSession++
    }

    /** Removes one header and its cells as one edit, keeping the draft rectangular. */
    fun removeColumn(
        expected: WorkspaceTableContent,
        column: Int,
    ) {
        if (busy || draft != expected || column !in expected.columns.indices) return
        if (expected.columns.size == 1 && expected.rows.isNotEmpty()) return
        draft =
            expected.copy(
                columns = expected.columns.filterIndexed { index, _ -> index != column },
                rows = expected.rows.map { row -> row.filterIndexed { index, _ -> index != column } },
            )
        gridSession++
    }

    fun edit(transform: (WorkspaceTableContent) -> WorkspaceTableContent) {
        if (!busy) draft = draft?.let(transform)
    }
}
