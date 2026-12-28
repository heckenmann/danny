/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield

/** A user decision for one occupied workspace destination. */
internal sealed interface WorkspaceConflictDecision {
    /** Retries the same server-owned operation at an unoccupied alternative name. */
    data class KeepBoth(
        /** New basename, not a path. */
        val name: String,
    ) : WorkspaceConflictDecision

    /** Leaves this item and its conflicting destination unchanged. */
    data object Skip : WorkspaceConflictDecision

    /** Replaces exactly the destination presented for confirmation. */
    data object Replace : WorkspaceConflictDecision

    /** Stops processing unresolved conflicts without undoing completed items. */
    data object CancelRemaining : WorkspaceConflictDecision
}

/** Uses only the authorized display name; final path validation remains server-owned. */
internal suspend fun requestWorkspaceTransferConflict(
    modalRequester: ComposeModalRequester,
    transfer: WorkspaceMutation.Transfer,
    conflict: WorkspaceMutationOutcome.Conflict,
): WorkspaceConflictDecision {
    val result = CompletableDeferred<WorkspaceConflictDecision>()
    val occupiedName = conflict.relativePath.substringAfterLast('/')
    val suggested = suggestAlternateWorkspaceName(occupiedName, transfer.source is WorkspaceMutationSource.Directory)
    modalRequester.request(
        ComposeContentModal(
            title = "Workspace name already in use",
            onDismiss = { if (!result.complete(WorkspaceConflictDecision.CancelRemaining)) return@ComposeContentModal },
        ) { dismiss ->
            var name by remember { mutableStateOf(suggested) }

            fun finish(decision: WorkspaceConflictDecision) {
                if (result.complete(decision)) dismiss()
            }
            ModalDialogLayout(
                body = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("An item named “$occupiedName” already exists. Completed transfers are kept.")
                        if (conflict.replacement != null || conflict.directoryReplacement != null) {
                            val detail =
                                if (transfer.source is WorkspaceMutationSource.Directory) {
                                    "Replace overwrites the existing folder with the selected folder."
                                } else {
                                    "Replace overwrites the existing file with the selected file."
                                }
                            Text(detail)
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            singleLine = true,
                            label = { Text("Different name") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                footer = {
                    modalSecondaryButton(label = "Cancel remaining", onClick = { finish(WorkspaceConflictDecision.CancelRemaining) })
                    modalSecondaryButton(label = "Skip", onClick = { finish(WorkspaceConflictDecision.Skip) })
                    if (conflict.replacement != null || conflict.directoryReplacement != null) {
                        modalSecondaryButton(label = "Replace", onClick = { finish(WorkspaceConflictDecision.Replace) })
                    }
                    modalPrimaryButton(
                        label = "Keep both",
                        enabled = name.isNotBlank() && name.trim() != occupiedName && name.none { it == '/' || it == '\\' },
                        onClick = { finish(WorkspaceConflictDecision.KeepBoth(name.trim())) },
                    )
                },
            )
        },
    )
    val decision = result.await()
    // Let the current modal fully dismiss before another collision can request one.
    yield()
    return decision
}

/** Places the copy marker before a file extension, without treating a leading dot as an extension. */
internal fun suggestAlternateWorkspaceName(
    name: String,
    directory: Boolean,
): String {
    val dot = name.lastIndexOf('.')
    return if (!directory && dot in 1 until name.lastIndex) {
        "${name.substring(0, dot)} (copy)${name.substring(dot)}"
    } else {
        "$name (copy)"
    }
}
