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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton

/** Opens a focused rename field with the editable portion of the name selected. */
internal fun workspaceRenameModal(
    title: String,
    currentName: String,
    isDirectory: Boolean = false,
    onRename: (String, dismiss: () -> Unit) -> Unit,
): ComposeContentModal {
    val focus = FocusRequester()
    return ComposeContentModal(title = title, initialFocus = focus) { dismiss ->
        RenameFileDialog(currentName, isDirectory, focus, dismiss) { onRename(it, dismiss) }
    }
}

@Composable
private fun RenameFileDialog(
    currentName: String,
    isDirectory: Boolean,
    focus: FocusRequester,
    onCancel: () -> Unit,
    onRename: (String) -> Unit,
) {
    var name by remember(currentName, isDirectory) {
        val dot = currentName.lastIndexOf('.')
        val end = if (!isDirectory && dot in 1 until currentName.lastIndex) dot else currentName.length
        mutableStateOf(TextFieldValue(currentName, TextRange(0, end)))
    }
    ModalDialogLayout(
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("File name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalPrimaryButton(
                label = "Rename",
                enabled = name.text.isNotBlank(),
                onClick = { onRename(name.text.trim()) },
            )
        },
    )
}
