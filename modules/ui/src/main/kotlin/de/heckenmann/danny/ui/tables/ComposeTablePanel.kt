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
import de.heckenmann.danny.protocol.WorkspaceTablePage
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
) {
    if (port == null) {
        Text("Tables are unavailable in this session.")
        return
    }
    val scope = rememberCoroutineScope()
    val actions = remember(port, modalRequester, state, scope) { TablePanelActions(port, modalRequester, state, scope) }
    ObserveTableChanges(port, files, state)

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TablePanelToolbar(state, port, actions)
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
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { actions.switch { state.newTable() } }, enabled = !state.busy) { Text("New") }
        TableOpenMenu(port, state, actions)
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
private fun TableOpenMenu(
    port: WorkspaceTablePort,
    state: TablePanelState,
    actions: TablePanelActions,
) {
    var page by remember { mutableStateOf(WorkspaceTablePage(emptyList(), null)) }
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = {
                actions.perform("Could not list tables.") {
                    page = withContext(Dispatchers.IO) { port.list() }
                    menuOpen = true
                }
            },
            enabled = !state.busy,
        ) { Text("Open") }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (page.entries.isEmpty()) DropdownMenuItem(text = { Text("No saved tables") }, onClick = {}, enabled = false)
            page.entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.fileName) },
                    onClick = {
                        menuOpen = false
                        actions.switch { state.open(withContext(Dispatchers.IO) { port.open(entry.id) }) }
                    },
                )
            }
            page.nextOffset?.let { offset ->
                DropdownMenuItem(
                    text = { Text("More tables") },
                    onClick = {
                        actions.perform("Could not list tables.") { page = withContext(Dispatchers.IO) { port.list(offset) } }
                    },
                )
            }
        }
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
        onValueChange = { name -> state.edit { it.copy(name = name) } },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy,
        label = { Text(if (state.dirty) "Table name • Unsaved" else "Table name") },
        singleLine = true,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { state.addColumn() }, enabled = !state.busy && draft.columns.size < 128) { Text("Add column") }
        TextButton(
            onClick = { state.edit { it.copy(rows = it.rows + listOf(List(it.columns.size) { "" })) } },
            enabled =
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
