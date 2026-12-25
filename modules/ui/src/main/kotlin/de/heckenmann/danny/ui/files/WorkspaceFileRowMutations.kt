/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.requestConfirmation

/** Dispatches only the explicit mutation shortcuts of a selected, focused file row. */
internal fun KeyEvent.dispatchWorkspaceMutation(
    rename: () -> Unit,
    delete: () -> Unit,
): Boolean {
    if (type != KeyEventType.KeyDown || isCtrlPressed || isAltPressed || isShiftPressed) return false
    val action =
        when {
            !isMetaPressed && key == Key.F2 -> rename
            !isMetaPressed && key == Key.Delete -> delete
            isMetaPressed && key == Key.Backspace -> delete
            else -> return false
        }
    action()
    return true
}

/** Requests the same exact-file confirmation from the menu and the keyboard. */
internal fun requestWorkspaceFileDeletion(
    file: WorkspaceFile,
    workspace: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
) {
    modalRequester.requestConfirmation(
        ComposeConfirmationModal(
            title = "Delete workspace file?",
            message = "Delete '${file.relativePath}' from the managed workspace and metadata store.",
            confirmDescription = "Delete workspace file",
        ) {
            workspace.deleteFile(file.id)
            setStatus("Deleted ${file.relativePath}")
            refresh()
        },
    )
}
