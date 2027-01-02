/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** An application chosen for a single client-local workspace copy. */
sealed interface WorkspaceApplicationChoice {
    /** Application identified through the desktop's file associations. */
    data class Associated(
        /** Opaque identity from the client desktop's association list. */
        val id: String,
        /** Application name shown to the user. */
        val name: String,
    ) : WorkspaceApplicationChoice

    /** Application selected directly through the desktop's file picker. */
    data class Local(
        /** Client-local application path returned by the native picker. */
        val path: Path,
    ) : WorkspaceApplicationChoice
}

/** Requests a choice in the workspace window and waits without blocking the desktop. */
suspend fun ComposeModalRequester.chooseWorkspaceApplication(
    fileName: String,
    associated: List<WorkspaceApplicationChoice.Associated>,
    extensions: Set<String>?,
    isApplication: (Path) -> Boolean,
): WorkspaceApplicationChoice? =
    withContext(Dispatchers.Main) {
        val choice = CompletableDeferred<WorkspaceApplicationChoice?>()
        request(
            ComposeContentModal(title = "Open with", onDismiss = { choice.complete(null) }) { dismiss ->
                DisposableEffect(choice) { onDispose { choice.complete(null) } }
                WorkspaceApplicationPicker(fileName, associated, extensions, isApplication) { selection ->
                    choice.complete(selection)
                    dismiss()
                }
            },
        )
        try {
            choice.await()
        } finally {
            choice.cancel()
        }
    }

@Composable
private fun WorkspaceApplicationPicker(
    fileName: String,
    associated: List<WorkspaceApplicationChoice.Associated>,
    extensions: Set<String>?,
    isApplication: (Path) -> Boolean,
    onChoice: (WorkspaceApplicationChoice?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<WorkspaceApplicationChoice?>(null) }
    var browsing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker =
        rememberFilePickerLauncher(
            type = FileKitType.File(extensions),
            dialogSettings = FileKitDialogSettings.createDefault().copy(title = "Choose an application"),
            onError = {
                browsing = false
                error = "Could not open the application picker. Try again."
            },
        ) { application: PlatformFile? ->
            if (application == null) {
                browsing = false
            } else {
                val path = application.file.toPath()
                scope.launch {
                    if (withContext(Dispatchers.IO) { isApplication(path) }) {
                        selected = WorkspaceApplicationChoice.Local(path)
                    } else {
                        error = "Choose an application that can be launched on this computer."
                    }
                    browsing = false
                }
            }
        }
    WorkspaceApplicationChoices(
        fileName = fileName,
        associated = associated,
        selected = selected,
        onSelect = { selected = it },
        onBrowse = {
            error = null
            browsing = true
            picker.launch()
        },
        onChoice = onChoice,
        enabled = !browsing,
        error = error,
    )
}

@Composable
internal fun WorkspaceApplicationChoices(
    fileName: String,
    associated: List<WorkspaceApplicationChoice.Associated>,
    selected: WorkspaceApplicationChoice?,
    onSelect: (WorkspaceApplicationChoice.Associated) -> Unit,
    onBrowse: () -> Unit,
    onChoice: (WorkspaceApplicationChoice?) -> Unit,
    enabled: Boolean = true,
    error: String? = null,
) {
    ModalDialogLayout(
        body = {
            Text(fileName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (associated.isEmpty()) {
                Text("No apps are associated with this file type. You can browse for an application.")
            } else {
                Text("Associated apps", style = MaterialTheme.typography.labelLarge)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(associated, key = WorkspaceApplicationChoice.Associated::id) { application ->
                        ApplicationChoiceRow(application.name, selected == application, enabled) { onSelect(application) }
                    }
                }
            }
            (selected as? WorkspaceApplicationChoice.Local)?.let {
                Text("Selected application", style = MaterialTheme.typography.labelLarge)
                Text(it.path.toString(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = onBrowse, enabled = enabled) { ButtonLabel(Icons.Filled.FolderOpen, "Browse for an application…") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        },
        footer = {
            modalSecondaryButton(label = "Cancel", enabled = enabled, onClick = { onChoice(null) })
            modalPrimaryButton(label = "Open copy", enabled = enabled && selected != null, onClick = { selected?.let(onChoice) })
        },
    )
}

@Composable
private fun ApplicationChoiceRow(
    name: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    shape,
                ).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
