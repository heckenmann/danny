/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Text
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalSaveButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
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
                ModalDialogLayout(
                    body = { Text("Save your changes before switching tables?") },
                    footer = {
                        modalSaveButton("Save and switch") {
                            dismiss()
                            perform("Could not save. Reopen the table if it was changed elsewhere.") { saveAndSwitch(action) }
                        }
                        modalSecondaryButton("Discard and switch", Icons.Filled.DeleteOutline) {
                            dismiss()
                            perform("Could not switch tables.", action)
                        }
                        modalSecondaryButton("Cancel", onClick = dismiss)
                    },
                )
            },
        )
    }

    private suspend fun saveAndSwitch(action: suspend () -> Unit) {
        save()
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The first table has already been saved. Do not retry its write or report it as failed.
            state.status = "Table saved. Could not open the selected table."
        }
    }

    fun requestDelete() {
        val selected = state.saved ?: return
        if (state.busy || state.dirty || state.remoteChange) return
        modalRequester.request(
            ComposeContentModal(title = "Delete table?") { dismiss ->
                ModalDialogLayout(
                    body = { Text("Permanently delete \"${selected.content.name}\" from this workspace?") },
                    footer = {
                        modalSecondaryButton("Cancel", onClick = dismiss)
                        modalSecondaryButton("Delete table", Icons.Filled.Delete) {
                            dismiss()
                            if (state.saved == selected && !state.dirty && !state.remoteChange) {
                                perform("Could not delete the table. Reopen it and try again.") {
                                    withContext(Dispatchers.IO) { port.delete(selected.id, selected.revision) }
                                    state.clearDeleted(selected)
                                }
                            }
                        }
                    },
                )
            },
        )
    }
}
