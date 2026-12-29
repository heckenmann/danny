/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableEntry
import de.heckenmann.danny.protocol.WorkspaceTablePage
import de.heckenmann.danny.ui.components.ButtonLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lists workspace sources; the server validates their contents when previewing. */
internal fun workspaceImportPage(
    files: WorkspaceFilePort,
    offset: Int,
): WorkspaceTablePage {
    val pageSize = 50
    val candidates =
        files
            .listFiles()
            .asSequence()
            .sortedBy { it.relativePath }
            .drop(offset)
            .take(pageSize + 1)
            .toList()
    return WorkspaceTablePage(
        candidates.take(pageSize).map { WorkspaceTableEntry(it.id, it.relativePath) },
        (offset + pageSize).takeIf { candidates.size > pageSize },
    )
}

@Composable
internal fun TableSelectionMenu(
    state: TablePanelState,
    actions: TablePanelActions,
    label: String,
    loadPage: (Int) -> WorkspaceTablePage,
    select: (WorkspaceTableEntry) -> Unit,
) {
    var page by remember { mutableStateOf(WorkspaceTablePage(emptyList(), null)) }
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = {
                actions.perform("Could not list tables.") {
                    page = withContext(Dispatchers.IO) { loadPage(0) }
                    menuOpen = true
                }
            },
            enabled = !state.busy,
        ) { ButtonLabel(Icons.Filled.FolderOpen, label) }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (page.entries.isEmpty()) DropdownMenuItem(text = { Text("No saved tables") }, onClick = {}, enabled = false)
            page.entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.fileName) },
                    onClick = {
                        menuOpen = false
                        select(entry)
                    },
                )
            }
            page.nextOffset?.let { offset ->
                DropdownMenuItem(
                    text = { Text("More tables") },
                    onClick = {
                        actions.perform("Could not list tables.") { page = withContext(Dispatchers.IO) { loadPage(offset) } }
                    },
                )
            }
        }
    }
}
