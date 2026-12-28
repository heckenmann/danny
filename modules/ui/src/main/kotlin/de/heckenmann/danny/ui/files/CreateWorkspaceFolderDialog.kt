/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Creates the folder off the UI thread and publishes the confirmed relative path. */
internal fun workspaceFolderCreationModal(
    scope: CoroutineScope,
    port: WorkspaceFilePort,
    directory: String,
    setStatus: (String) -> Unit,
    onCreated: (String) -> Unit,
): ComposeContentModal =
    ComposeContentModal(title = "Create folder") { dismiss ->
        CreateWorkspaceFolderDialog(
            onCancel = dismiss,
            onCreate = { name ->
                scope.launch {
                    workspaceIo { port.createDirectory(directory, name) }
                        .onSuccess {
                            setStatus("Created folder $it")
                            onCreated(it)
                            dismiss()
                        }.onFailure { setStatus(it.toUiErrorMessage()) }
                }
            },
        )
    }

/** Collects a name for a new managed workspace directory. */
@Composable
internal fun CreateWorkspaceFolderDialog(
    onCancel: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    ModalDialogLayout(
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalPrimaryButton(
                label = "Create folder",
                enabled = name.isNotBlank(),
                onClick = { onCreate(name.trim()) },
            )
        },
    )
}
