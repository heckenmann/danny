/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.components.ButtonLabel

/** Exposes the same batch commands without making an empty destination depend on a focused file row. */
@Composable
internal fun WorkspaceBatchToolbar(
    selection: List<WorkspaceMutationSource>,
    currentDirectory: String,
    commands: WorkspaceBatchCommands,
) {
    if (selection.isEmpty() && !commands.canPaste) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selection.isNotEmpty()) SelectedWorkspaceActions(selection, commands)
        if (commands.canPaste) {
            TextButton(onClick = {
                if (!commands.paste(currentDirectory)) return@TextButton
            }) { ButtonLabel(Icons.Filled.ContentPaste, "Paste here") }
        }
    }
}

@Composable
private fun SelectedWorkspaceActions(
    selection: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = commands.enabled) {
            ButtonLabel(Icons.Filled.MoreHoriz, "Actions (${selection.size})")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val directory = selection.singleOrNull() as? WorkspaceMutationSource.Directory
            if (directory != null) {
                FileMenuItem("Rename", Icons.Filled.DriveFileRenameOutline, onClick = {
                    if (commands.renameDirectory(directory)) open = false
                })
            }
            FileMenuItem("Copy", Icons.Filled.ContentCopy, onClick = {
                if (commands.capture(selection, false)) open = false
            })
            FileMenuItem("Cut", Icons.Filled.ContentCut, onClick = {
                if (commands.capture(selection, true)) open = false
            })
            FileMenuItem("Delete", Icons.Filled.DeleteOutline, onClick = {
                if (commands.delete(selection)) open = false
            })
        }
    }
}
