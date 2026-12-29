/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** Runs desktop requests and validates confirmation against the current local draft before sending it. */
internal class TablePanelActions(
    private val port: WorkspaceTablePort,
    private val modalRequester: ComposeModalRequester,
    private val state: TablePanelState,
    private val scope: CoroutineScope,
) {
    fun perform(
        failureMessage: String,
        action: suspend () -> Unit,
    ) {
        if (state.busy) return
        state.busy = true
        state.status = ""
        scope.launch {
            try {
                action()
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                state.status = failureMessage
            } finally {
                state.busy = false
            }
        }
    }

    fun previewLocalImport(
        importer: WorkspaceTableImportPort,
        selected: Path?,
    ) {
        // A dismissed native chooser must not stage anything or touch the draft.
        if (selected == null) return
        previewImport(importer) { importer.previewLocalTable(selected) }
    }

    fun previewImport(
        importer: WorkspaceTableImportPort,
        load: suspend () -> WorkspaceTableImportPreview,
    ) = perform("Could not preview the table. Check that the source is valid and still available.") {
        modalRequester.request(tableImportPreviewModal(importer, load(), state, this))
    }

    suspend fun save() {
        val content = state.draft ?: return
        val saved = state.saved
        state.open(withContext(Dispatchers.IO) { port.save(saved?.id, saved?.revision, content) }, keepGrid = true)
        state.status = "Table saved."
    }

    fun switch(action: suspend () -> Unit) {
        if (!state.dirty) {
            perform("Could not open the table.", action)
            return
        }
        modalRequester.request(
            ComposeContentModal(title = "Unsaved table changes") { dismiss ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Save your changes before switching tables?")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            dismiss()
                            perform("Could not save and switch. Reopen the table if it was changed elsewhere.") {
                                save()
                                action()
                            }
                        }) { ButtonLabel(Icons.Filled.Save, "Save and switch") }
                        TextButton(onClick = {
                            dismiss()
                            perform("Could not switch tables.", action)
                        }) { ButtonLabel(Icons.Filled.DeleteOutline, "Discard and switch") }
                        TextButton(onClick = dismiss) { ButtonLabel(Icons.Filled.Close, "Cancel") }
                    }
                }
            },
        )
    }

    fun requestDelete() {
        val selected = state.saved ?: return
        if (state.busy || state.dirty || state.remoteChange) return
        modalRequester.request(
            ComposeContentModal(title = "Delete table?") { dismiss ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Permanently delete \"${selected.content.name}\" from this workspace?")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = dismiss) { ButtonLabel(Icons.Filled.Close, "Cancel") }
                        TextButton(onClick = {
                            dismiss()
                            if (state.saved == selected && !state.dirty && !state.remoteChange) {
                                perform("Could not delete the table. Reopen it and try again.") {
                                    withContext(Dispatchers.IO) { port.delete(selected.id, selected.revision) }
                                    state.clearDeleted(selected)
                                }
                            }
                        }) { ButtonLabel(Icons.Filled.Delete, "Delete table", color = MaterialTheme.colorScheme.error) }
                    }
                }
            },
        )
    }
}
