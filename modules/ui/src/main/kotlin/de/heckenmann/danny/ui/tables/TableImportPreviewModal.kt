/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WORKSPACE_TABLE_NAME_LIMIT
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.isWorkspaceTableName
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Presents a read-only sample and creates a separate table only after explicit confirmation. */
internal fun tableImportPreviewModal(
    importer: WorkspaceTableImportPort,
    preview: WorkspaceTableImportPreview,
    state: TablePanelState,
    actions: TablePanelActions,
): ComposeContentModal {
    var handled = false
    var current by mutableStateOf(preview)
    var selectionError by mutableStateOf(false)
    return ComposeContentModal(
        title = "Import table copy",
        canDismiss = { !state.busy },
        onDismiss = {
            if (!handled) {
                handled = true
                actions.perform("The preview could not be discarded. It will expire automatically.") {
                    withContext(Dispatchers.IO) { importer.cancelTableImport(current.id) }
                }
            }
        },
    ) { dismiss ->
        var name by remember { mutableStateOf("") }
        val canConfirm = canConfirm(current, name, state.busy, selectionError)
        ModalDialogLayout(
            body = {
                TableImportSampleContent(current, state.busy, selectionError) { sheet ->
                    selectionError = false
                    actions.perform("Could not switch worksheet.") {
                        selectSheet(
                            importer,
                            current.id,
                            sheet,
                            onSuccess = { current = it },
                            onFailure = { selectionError = true },
                        )
                    }
                }
                TableImportNameField(name) { name = it }
            },
            footer = {
                TextButton(onClick = dismiss, enabled = !state.busy) { ButtonLabel(Icons.Filled.Close, "Cancel") }
                Button(
                    onClick = {
                        if (!handled && canConfirm) {
                            handled = true
                            dismiss()
                            actions.perform("Could not import the copy. Reopen the preview and try again.") {
                                confirmCopy(importer, current.id, name.trim(), state)
                            }
                        }
                    },
                    enabled = canConfirm,
                ) { ButtonLabel(Icons.Filled.ContentCopy, "Create table copy") }
            },
        )
    }
}

@Composable
private fun TableImportNameField(
    name: String,
    onChange: (String) -> Unit,
) {
    val invalidName = name.isNotBlank() && !isWorkspaceTableName(name.trim())
    OutlinedTextField(
        value = name,
        onValueChange = onChange,
        label = { Text("New table name") },
        singleLine = true,
        isError = invalidName,
        supportingText = {
            if (invalidName) Text("Use up to $WORKSPACE_TABLE_NAME_LIMIT characters without slashes or control characters.")
        },
    )
}

private fun canConfirm(
    preview: WorkspaceTableImportPreview,
    name: String,
    busy: Boolean,
    selectionError: Boolean,
): Boolean = (preview.sheets.isEmpty() || preview.selectedSheet != null) && isWorkspaceTableName(name.trim()) && !busy && !selectionError

private suspend fun selectSheet(
    importer: WorkspaceTableImportPort,
    previewId: String,
    sheet: String,
    onSuccess: (WorkspaceTableImportPreview) -> Unit,
    onFailure: () -> Unit,
) {
    try {
        onSuccess(withContext(Dispatchers.IO) { importer.selectTableImportSheet(previewId, sheet) })
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        onFailure()
    }
}

private suspend fun confirmCopy(
    importer: WorkspaceTableImportPort,
    previewId: String,
    name: String,
    state: TablePanelState,
) {
    val created =
        try {
            withContext(Dispatchers.IO) { importer.confirmTableImport(previewId, name) }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    importer.cancelTableImport(previewId)
                } catch (_: Exception) {
                    // A consumed or expired preview does not need cleanup.
                }
            }
        }
    state.status = "Imported ${created.fileName}. Open it from the table list."
}

@Composable
private fun TableImportSampleContent(
    preview: WorkspaceTableImportPreview,
    busy: Boolean,
    selectionError: Boolean,
    onSelect: (String) -> Unit,
) {
    if (preview.sheets.isNotEmpty()) TableImportSheetPicker(preview, busy, onSelect)
    if (selectionError) Text("Could not preview that sheet. Choose a sheet to retry.", color = MaterialTheme.colorScheme.error)
    if (preview.sheets.isEmpty() || preview.selectedSheet != null) Text("${preview.rowCount} rows · ${preview.columnCount} columns")
    Text("Preview only. The source and your current draft will not change.")
    preview.warnings.forEach { Text(it) }
    Text(preview.headers.joinToString("  |  "))
    preview.rows.forEach { row -> Text(row.joinToString("  |  ")) }
}

@Composable
private fun TableImportSheetPicker(
    preview: WorkspaceTableImportPreview,
    busy: Boolean,
    onSelect: (String) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { menuOpen = true }, enabled = !busy) {
            ButtonLabel(Icons.Filled.GridOn, preview.selectedSheet?.let { "Worksheet: $it" } ?: "Choose worksheet")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            preview.sheets.forEach { sheet ->
                DropdownMenuItem(
                    text = { Text(sheet) },
                    onClick = {
                        menuOpen = false
                        onSelect(sheet)
                    },
                )
            }
        }
    }
}
