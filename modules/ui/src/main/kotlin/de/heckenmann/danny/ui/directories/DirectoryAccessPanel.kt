/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ClientDirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryChangePort
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserPort
import de.heckenmann.danny.protocol.ServerDirectoryPickerEntry
import de.heckenmann.danny.ui.components.ActionIconButton
import de.heckenmann.danny.ui.components.PanelContentCard
import de.heckenmann.danny.ui.components.PanelInfoBox
import de.heckenmann.danny.ui.components.PanelSection
import de.heckenmann.danny.ui.components.ScrollableColumn
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import de.heckenmann.danny.ui.modal.requestConfirmation
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberDirectoryPickerLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Manages explicit local directory grants without performing filesystem I/O in Compose. */
@Composable
fun DirectoryAccessPanel(
    directoryAccess: DirectoryGrantAdministrationPort,
    clientDirectoryAccess: ClientDirectoryGrantAdministrationPort,
    modalRequester: ComposeModalRequester,
    directoryChanges: DirectoryChangePort? = null,
    grantedDirectoryBrowser: GrantedDirectoryBrowserPort? = null,
) {
    val scope = rememberCoroutineScope()
    var grants by remember { mutableStateOf(emptyList<DirectoryGrantView>()) }
    var browsingGrantId by remember(directoryAccess) { mutableStateOf<String?>(null) }
    var serverSelection by remember { mutableStateOf<ServerDirectoryPickerEntry?>(null) }
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(DirectoryAccessMode.READ_ONLY) }
    var status by remember { mutableStateOf<String?>(null) }
    val refresh = {
        scope.launch {
            grants = withContext(Dispatchers.IO) { directoryAccess.listGrants() }
        }
        Unit
    }
    LaunchedEffect(directoryAccess) { refresh() }
    ScrollableColumn("Directory access scrollbar", verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelSection("Grant directory access") {
            PanelInfoBox("Choose a directory on this computer and grant only the access it needs.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = serverSelection?.location.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Local directory") },
                    modifier = Modifier.weight(1f),
                )
                ActionIconButton(
                    Icons.Filled.FolderOpen,
                    "Browse local directories",
                    onClick = {
                        modalRequester.request(
                            ComposeContentModal("Choose local directory") { dismiss ->
                                ServerDirectoryPicker(
                                    directoryAccess = directoryAccess,
                                    onSelect = {
                                        serverSelection = it
                                        if (name.isBlank()) name = it.displayName
                                        dismiss()
                                    },
                                    onDismiss = dismiss,
                                )
                            },
                        )
                    },
                )
            }
            OutlinedTextField(name, { name = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth())
            Text("Access mode", style = MaterialTheme.typography.labelLarge)
            DirectoryAccessModeSelector(mode, onModeChange = { mode = it })
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                modalPrimaryButton(
                    "Grant directory",
                    icon = Icons.Filled.Add,
                    enabled = serverSelection != null,
                ) {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val selection = requireNotNull(serverSelection)
                                directoryAccess.addServerGrant(selection.selectionId, name, mode)
                            }
                        }.onSuccess {
                            serverSelection = null
                            name = ""
                            status = "Directory granted"
                            refresh()
                        }.onFailure { status = it.message }
                    }
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        PanelSection("Granted directories (${grants.size})") {
            if (grants.isEmpty()) {
                PanelInfoBox("No additional local directories have been granted.")
            } else {
                grants.forEach { grant ->
                    val browse = grantedDirectoryBrowser?.takeIf { grant.available }?.let { { browsingGrantId = grant.id } }
                    GrantRow(grant, directoryAccess, clientDirectoryAccess, modalRequester, refresh, browse)
                }
            }
        }
        val opened = grants.firstOrNull { it.id == browsingGrantId && it.available }
        if (opened != null && grantedDirectoryBrowser != null) {
            GrantedDirectoryBrowser(opened, grantedDirectoryBrowser, directoryChanges) { browsingGrantId = null }
        }
    }
}

@Composable
private fun GrantRow(
    grant: DirectoryGrantView,
    directoryAccess: DirectoryGrantAdministrationPort,
    clientDirectoryAccess: ClientDirectoryGrantAdministrationPort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    browse: (() -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var name by remember(grant.id, grant.displayName) { mutableStateOf(grant.displayName) }
    var mode by remember(grant.id, grant.mode) { mutableStateOf(grant.mode) }
    var operationError by remember(grant.id) { mutableStateOf<String?>(null) }
    val reactivationPicker =
        rememberDirectoryPickerLauncher { selected: PlatformFile? ->
            selected?.file?.let { directory ->
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            directoryAccess.reactivateClientGrant(
                                clientDirectoryAccess.reactivateDirectoryGrant(grant.id, directory.absolutePath, grant.mode),
                            )
                        }
                    }.onSuccess { refresh() }.onFailure { operationError = it.message ?: "Could not reconnect the directory" }
                }
            }
        }
    PanelContentCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(grant.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (grant.origin == DirectoryGrantOrigin.CLIENT) "Previously selected directory" else "Local directory",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (grant.available) "Available" else "Unavailable",
                style = MaterialTheme.typography.labelLarge,
                color = if (grant.available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        grant.location?.let {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Location", style = MaterialTheme.typography.labelMedium)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        grant.diagnostic?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        operationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(name, { name = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth())
        Text("Access mode", style = MaterialTheme.typography.labelLarge)
        DirectoryAccessModeSelector(mode, onModeChange = { mode = it })
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            if (grant.origin == DirectoryGrantOrigin.CLIENT && !grant.available) {
                modalSecondaryButton("Reselect directory", icon = Icons.Filled.FolderOpen) {
                    reactivationPicker.launch()
                }
            }
            browse?.let { modalSecondaryButton("Browse files", icon = Icons.Filled.FolderOpen, onClick = it) }
            modalSecondaryButton("Remove", icon = Icons.Filled.Delete) {
                modalRequester.requestConfirmation(
                    ComposeConfirmationModal(
                        "Remove directory access?",
                        "Revoke '${grant.displayName}' immediately.",
                        "Remove directory grant",
                    ) {
                        scope.launch {
                            withContext(Dispatchers.IO) { directoryAccess.removeGrant(grant.id) }
                            if (grant.origin == DirectoryGrantOrigin.CLIENT) clientDirectoryAccess.revokeDirectoryGrant(grant.id)
                            refresh()
                        }
                    },
                )
            }
            modalPrimaryButton("Save changes", icon = Icons.Filled.Save) {
                scope.launch {
                    withContext(Dispatchers.IO) { directoryAccess.updateGrant(grant.id, name, mode) }
                    refresh()
                }
            }
        }
    }
}
