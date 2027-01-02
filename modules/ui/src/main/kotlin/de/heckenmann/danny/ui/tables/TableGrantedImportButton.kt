/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.directories.GrantedDirectoryBrowser
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Directory references come from the same authorized browser as the Directory Access panel. */
internal data class TableGrantedSources(
    /** Port for listing existing directory grants. */
    val grants: DirectoryGrantAdministrationPort,
    /** Port for browsing a granted directory. */
    val browser: GrantedDirectoryBrowserPort,
)

@Composable
internal fun TableGrantedImportButton(
    sources: TableGrantedSources,
    importer: WorkspaceTableImportPort,
    state: TablePanelState,
    actions: TablePanelActions,
    requester: ComposeModalRequester,
) {
    TextButton(
        onClick = {
            actions.perform("Could not check shared folders.") {
                val grants = withContext(Dispatchers.IO) { sources.grants.listGrants().filter { it.available } }
                requester.request(
                    ComposeContentModal(title = "Import from shared folder") { dismiss ->
                        TableGrantPicker(grants, sources.browser) { grant, relativePath ->
                            dismiss()
                            actions.previewImport(importer) {
                                withContext(Dispatchers.IO) { importer.previewGrantedTable(grant.id, relativePath) }
                            }
                        }
                    },
                )
            }
        },
        enabled = !state.busy,
    ) { ButtonLabel(Icons.Filled.FolderOpen, "Import shared file") }
}

@Composable
private fun TableGrantPicker(
    grants: List<DirectoryGrantView>,
    browser: GrantedDirectoryBrowserPort,
    onSelect: (DirectoryGrantView, String) -> Unit,
) {
    var grant by remember { mutableStateOf<DirectoryGrantView?>(null) }
    val active = grant
    when {
        active != null ->
            GrantedDirectoryBrowser(
                active,
                browser,
                changes = null,
                acceptFile = { true },
                onSelectFile = { onSelect(active, it) },
                onClose = { grant = null },
            )
        grants.isEmpty() -> Text("No shared folders are available. Share one in Directory Access first.")
        else ->
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(grants, key = { it.id }) { candidate ->
                    TextButton(onClick = { grant = candidate }) { ButtonLabel(Icons.Filled.Folder, candidate.displayName) }
                }
            }
    }
}
