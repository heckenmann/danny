/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.ui.components.ButtonLabel
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import ua.wwind.table.EditableTable
import ua.wwind.table.component.TableCellTextField
import ua.wwind.table.component.TableTextFieldDefaults
import ua.wwind.table.config.TableSettings
import ua.wwind.table.data.SortOrder
import ua.wwind.table.editableTableColumns
import ua.wwind.table.state.SortState
import ua.wwind.table.state.TableState
import ua.wwind.table.state.rememberTableState

/** Renders a managed table while keeping displayed row and column coordinates separate from stored ones. */
@Composable
internal fun TableGrid(
    draft: WorkspaceTableContent,
    enabled: Boolean,
    onCell: (Int, Int, String) -> Unit,
    onColumn: (Int, String) -> Unit,
    onApplyColumnOrder: (WorkspaceTableContent, List<Int>) -> Unit,
    onRemoveRow: (WorkspaceTableContent, Int) -> Unit,
    onRemoveColumn: (WorkspaceTableContent, Int) -> Unit,
    modifier: Modifier = Modifier,
    structureEditable: Boolean = true,
) {
    if (draft.columns.isEmpty()) {
        Text("Add a column to start entering data.", modifier = modifier)
        return
    }
    val keys =
        remember(draft.columns.size) {
            draft.columns.indices
                .toList()
                .toImmutableList()
        }
    val readOnlyCells = remember(draft.readOnlyCells) { draft.readOnlyCells.toHashSet() }
    // A changed schema recreates WWind's state. Keep valid presentation settings when adding a column.
    val presentation = remember { TableGridPresentation() }
    val state =
        rememberTableState(
            columns = keys,
            initialSort = presentation.sort?.takeIf { it.column in keys },
            initialOrder = (presentation.order.filter { it in keys } + keys.filterNot { it in presentation.order }).toImmutableList(),
            initialWidths = presentation.widths.filterKeys { it in keys }.toImmutableMap(),
            settings = TableSettings(editingEnabled = true),
        )
    LaunchedEffect(state) {
        snapshotFlow { Triple(state.sort, state.columns.order.toList(), state.columns.explicitWidths) }.collect { (sort, order, widths) ->
            presentation.sort = sort
            presentation.order = order
            presentation.widths = widths
        }
    }

    val sorted = remember(draft.rows, state.sort) { orderedTableRows(draft, state.sort) }
    var orderDuringEdit by remember(state) { mutableStateOf<List<Int>?>(null) }
    val visible = if (state.editing.rowIndex != null) orderDuringEdit?.takeIf { it.size == sorted.size } ?: sorted else sorted
    // WWind selections are positions; do not retain a position if sorting moved the source row.
    LaunchedEffect(state, visible) { state.selection.clear() }
    val columns = buildTableGridColumns(draft, enabled, structureEditable, readOnlyCells, onCell, onColumn)
    Column(modifier) {
        EditableTable(
            itemsCount = visible.size,
            itemAt = visible::getOrNull,
            rowKeyAt = { visible[it] },
            state = state,
            columns = columns,
            tableData = draft,
            modifier = Modifier.weight(1f),
            onRowEditStart = { _, _ -> orderDuringEdit = visible },
        )
        if (structureEditable) TableGridActions(draft, enabled, state, visible, onApplyColumnOrder, onRemoveRow, onRemoveColumn)
    }
}

/** Builds column renderers which retain the source coordinates after a display reorder. */
private fun buildTableGridColumns(
    draft: WorkspaceTableContent,
    enabled: Boolean,
    structureEditable: Boolean,
    readOnlyCells: Set<WorkspaceTableCellPosition>,
    onCell: (Int, Int, String) -> Unit,
    onColumn: (Int, String) -> Unit,
) = editableTableColumns<Int, Int, WorkspaceTableContent> {
    draft.columns.forEachIndexed { index, column ->
        column(index, valueOf = { it }) {
            header {
                if (structureEditable) TableColumnNameField(column.name, enabled) { onColumn(index, it) } else Text(column.name)
            }
            title { column.name }
            width(min = 124.dp, pref = 156.dp)
            sortable()
            headerClickToSort(false)
            cell { row, table ->
                // Keep the text aligned with WWind's editor while leaving vertical alignment to the row.
                val padding = TableTextFieldDefaults.reducedContentPadding(top = 0.dp, bottom = 0.dp)
                Text(table.rows[row][index], modifier = Modifier.padding(padding), maxLines = 1)
            }
            editCell(canEdit = { row, _ -> enabled && WorkspaceTableCellPosition(row, index) !in readOnlyCells }) { row, table, _ ->
                TableCellTextField(
                    value = table.rows[row][index],
                    onValueChange = { onCell(row, index, it) },
                    modifier = Modifier.testTag("table-cell-editor-$row-$index"),
                    enabled = enabled,
                    singleLine = true,
                )
            }
        }
    }
}

/** Applies explicit draft edits; no action here alters a saved revision. */
@Composable
private fun TableGridActions(
    draft: WorkspaceTableContent,
    enabled: Boolean,
    state: TableState<Int>,
    visibleRows: List<Int>,
    onApplyOrder: (WorkspaceTableContent, List<Int>) -> Unit,
    onRemoveRow: (WorkspaceTableContent, Int) -> Unit,
    onRemoveColumn: (WorkspaceTableContent, Int) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val displayedOrder = state.columns.order.toList()
    val displayRow = state.selection.selectedCell?.rowIndex
    val sourceRow = displayRow?.let(visibleRows::getOrNull)
    Row {
        if (displayedOrder != draft.columns.indices.toList()) {
            TextButton(
                onClick = { if (state.editing.tryComplete()) onApplyOrder(draft, displayedOrder) },
                enabled = enabled,
            ) { ButtonLabel(Icons.Filled.Check, "Apply column order") }
        }
        TextButton(
            onClick = { if (sourceRow != null && state.editing.tryComplete()) onRemoveRow(draft, sourceRow) },
            enabled = enabled && sourceRow != null,
        ) { ButtonLabel(Icons.Filled.Remove, displayRow?.let { "Remove row ${it + 1}" } ?: "Remove selected row") }
        Box {
            TextButton(
                onClick = { menuOpen = true },
                enabled = enabled && (draft.columns.size > 1 || draft.rows.isEmpty()),
            ) { ButtonLabel(Icons.Filled.Remove, "Remove column") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                displayedOrder.forEachIndexed { index, source ->
                    DropdownMenuItem(
                        text = { Text("Remove column ${index + 1}: ${draft.columns[source].name}") },
                        onClick = {
                            menuOpen = false
                            if (enabled && state.editing.tryComplete()) onRemoveColumn(draft, source)
                        },
                    )
                }
            }
        }
    }
}

/** Keeps the compact inline editor's cursor stable while its value is copied to the draft. */
@Composable
private fun TableColumnNameField(
    name: String,
    enabled: Boolean,
    onRename: (String) -> Unit,
) {
    val field = rememberTextFieldState(name)
    val currentName by rememberUpdatedState(name)
    val rename by rememberUpdatedState(onRename)
    LaunchedEffect(field, enabled) {
        if (enabled) {
            snapshotFlow { field.text.toString() }.collect { text ->
                if (text != currentName) rename(text)
            }
        }
    }
    val color = MaterialTheme.colorScheme.onSurface
    BasicTextField(
        state = field,
        enabled = enabled,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = MaterialTheme.typography.labelLarge.copy(color = color),
        cursorBrush = SolidColor(color),
    )
}

/** Carries the display preferences over a WWind state replacement without changing the table document. */
private class TableGridPresentation {
    var sort: SortState<Int>? = null
    var order: List<Int> = emptyList()
    var widths: Map<Int, Dp> = emptyMap()
}

/** Stable, display-only sort: equal values retain source order. */
private fun orderedTableRows(
    draft: WorkspaceTableContent,
    sort: SortState<Int>?,
): List<Int> {
    val indices = draft.rows.indices.toList()
    if (sort == null) return indices
    val direction = if (sort.order == SortOrder.DESCENDING) -1 else 1
    return indices.sortedWith { left, right ->
        val comparison = draft.rows[left][sort.column].compareTo(draft.rows[right][sort.column], ignoreCase = true)
        comparison.compareTo(0) * direction
    }
}
