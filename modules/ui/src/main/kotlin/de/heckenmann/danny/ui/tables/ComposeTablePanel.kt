/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableExportFormat
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

/** Manages one table in a native workspace panel using the desktop transport. */
@Composable
internal fun TablePanel(
    port: WorkspaceTablePort?,
    files: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    state: TablePanelState,
    importer: WorkspaceTableImportPort? = null,
    grantedSources: TableGrantedSources? = null,
) {
    if (port == null) {
        Text("Tables are unavailable in this session.")
        return
    }
    val scope = rememberCoroutineScope()
    val actions = remember(port, modalRequester, state, scope) { TablePanelActions(port, modalRequester, state, scope) }
    ObserveTableChanges(port, files, state)

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TablePanelToolbar(state, port, actions) {
            if (importer != null) {
                TableSelectionMenu(state, actions, "Import from workspace", { offset -> workspaceImportPage(files, offset) }) { entry ->
                    actions.previewImport(importer) { withContext(Dispatchers.IO) { importer.previewManagedTable(entry.id) } }
                }
                TableLocalImportButton(importer, state, actions)
                if (grantedSources != null) {
                    TableGrantedImportButton(grantedSources, importer, state, actions, modalRequester)
                }
            }
        }
        if (state.remoteChange) {
            Text(
                "This table changed elsewhere. Your draft has not been overwritten.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.status.isNotEmpty()) Text(state.status)
        val draft = state.draft
        if (draft == null) {
            Text("Create a table or open one already in the workspace.")
            return@Column
        }
        if (draft.format == WorkspaceTableFormat.ODS && draft.readOnlyCells.isNotEmpty()) {
            Text("Formula cells and merged-cell placeholders are read-only to preserve the spreadsheet.")
        }
        TablePanelEditor(state, draft)
    }
}

@Composable
private fun ObserveTableChanges(
    port: WorkspaceTablePort,
    files: WorkspaceFilePort,
    state: TablePanelState,
) {
    LaunchedEffect(port, files, state.busy) {
        if (state.busy) return@LaunchedEffect
        val changes = Channel<Unit>(Channel.CONFLATED)
        val listener = files.addListener { changes.trySend(Unit) }
        changes.trySend(Unit)
        try {
            for (event in changes) {
                val opened = state.saved ?: continue
                try {
                    val latest = withContext(Dispatchers.IO) { port.open(opened.id) }
                    state.refresh(opened, latest)
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    // A disappearing file never discards the user's current draft.
                }
            }
        } finally {
            listener.close()
            changes.close()
        }
    }
}

@Composable
private fun TablePanelToolbar(
    state: TablePanelState,
    port: WorkspaceTablePort,
    actions: TablePanelActions,
    importMenu: @Composable () -> Unit,
) {
    var newMenuOpen by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            TextButton(onClick = { newMenuOpen = true }, enabled = !state.busy) { Text("New") }
            DropdownMenu(expanded = newMenuOpen, onDismissRequest = { newMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Danny table") },
                    onClick = {
                        newMenuOpen = false
                        actions.switch { state.newTable() }
                    },
                )
                DropdownMenuItem(
                    text = { Text("OpenDocument spreadsheet") },
                    onClick = {
                        newMenuOpen = false
                        actions.switch { state.newTable(WorkspaceTableFormat.ODS) }
                    },
                )
            }
        }
        TableSelectionMenu(state, actions, "Open", port::list) { entry ->
            actions.switch { state.open(withContext(Dispatchers.IO) { port.open(entry.id) }) }
        }
        importMenu()
        Button(
            onClick = { actions.perform("Could not save. Check the table name or reopen a newer revision.") { actions.save() } },
            enabled = state.dirty && !state.busy && !state.remoteChange,
        ) { Text("Save") }
        TableExportMenu(port, state, actions)
        TextButton(
            onClick = actions::requestDelete,
            enabled = !state.busy && !state.dirty && !state.remoteChange && state.saved != null,
        ) { Text("Delete") }
    }
}

@Composable
private fun TableExportMenu(
    port: WorkspaceTablePort,
    state: TablePanelState,
    actions: TablePanelActions,
) {
    var exportOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { exportOpen = true },
            enabled =
                !state.busy &&
                    !state.dirty &&
                    !state.remoteChange &&
                    state.saved
                        ?.content
                        ?.columns
                        ?.isNotEmpty() == true,
        ) { Text("Export") }
        DropdownMenu(expanded = exportOpen, onDismissRequest = { exportOpen = false }) {
            WorkspaceTableExportFormat.entries.forEach { format ->
                DropdownMenuItem(
                    text = { Text(if (format == WorkspaceTableExportFormat.CSV) "CSV" else "Markdown") },
                    onClick = {
                        exportOpen = false
                        val saved = state.saved
                        if (saved != null && !state.dirty && !state.remoteChange) {
                            actions.perform("Could not export. Reopen the table if it was changed elsewhere.") {
                                val file = withContext(Dispatchers.IO) { port.export(saved.id, saved.revision, format) }
                                state.status = "Exported to ${file.relativePath}."
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.TablePanelEditor(
    state: TablePanelState,
    draft: WorkspaceTableContent,
) {
    OutlinedTextField(
        value = draft.name,
        onValueChange = { name -> if (draft.format != WorkspaceTableFormat.ODS) state.edit { it.copy(name = name) } },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy && draft.format != WorkspaceTableFormat.ODS,
        label = {
            Text(
                when {
                    draft.format == WorkspaceTableFormat.ODS -> "Worksheet name (read-only)"
                    state.dirty -> "Table name • Unsaved"
                    else -> "Table name"
                },
            )
        },
        singleLine = true,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (draft.format != WorkspaceTableFormat.ODS) {
            TextButton(onClick = { state.addColumn() }, enabled = !state.busy && draft.columns.size < 128) { Text("Add column") }
        }
        TextButton(
            onClick = { state.edit { it.copy(rows = it.rows + listOf(List(it.columns.size) { "" })) } },
            enabled =
                draft.format != WorkspaceTableFormat.ODS &&
                    !state.busy &&
                    draft.columns.isNotEmpty() &&
                    draft.rows.size < 10_000 &&
                    (draft.rows.size + 1) * draft.columns.size <= 100_000,
        ) { Text("Add row") }
    }
    key(state.gridSession) {
        TableGrid(
            draft = draft,
            enabled = !state.busy,
            structureEditable = draft.format != WorkspaceTableFormat.ODS,
            onCell = { row, column, value -> state.editCell(row, column, value) },
            onColumn = { column, value -> state.editColumn(column, value) },
            onApplyColumnOrder = state::applyColumnOrder,
            onRemoveRow = state::removeRow,
            onRemoveColumn = state::removeColumn,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun TablePanelState.addColumn() =
    edit {
        if (it.rows.size * (it.columns.size + 1) > 100_000) {
            it
        } else {
            val names = it.columns.map(WorkspaceTableColumn::name).toSet()
            val name = generateSequence(1) { index -> index + 1 }.map { index -> "Column $index" }.first { name -> name !in names }
            it.copy(columns = it.columns + WorkspaceTableColumn(name, null), rows = it.rows.map { row -> row + "" })
        }
    }

private fun TablePanelState.editColumn(
    index: Int,
    name: String,
) = edit { draft ->
    draft.copy(columns = draft.columns.toMutableList().apply { this[index] = this[index].copy(name = name) })
}

private fun TablePanelState.editCell(
    row: Int,
    column: Int,
    value: String,
) = edit { draft ->
    val edited = draft.rows[row].toMutableList().apply { this[column] = value }
    draft.copy(rows = draft.rows.toMutableList().apply { this[row] = edited })
}
