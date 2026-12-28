/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton

/** Presents only the visible file's safe metadata snapshot, without requesting file content. */
internal fun workspaceFileProperties(
    file: WorkspaceFile,
    displayName: String,
): ComposeContentModal =
    ComposeContentModal(title = "File properties") { dismiss ->
        ModalDialogLayout(
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val properties =
                        listOf(
                            "Name" to displayName,
                            "Type" to if (file.sha256 == null) "Not checked" else file.mimeType.ifBlank { "Unknown" },
                            "Size" to formatWorkspaceFileSize(file.sizeBytes),
                            "Imported" to formatWorkspaceFileTimestamp(file.importedAt).ifBlank { "Unknown" },
                            "Modified" to formatWorkspaceFileTimestamp(file.modifiedAt.orEmpty()).ifBlank { "Unknown" },
                        )
                    for ((label, value) in properties) {
                        Column {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            Text(value, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            footer = { modalPrimaryButton(label = "Done", onClick = dismiss) },
        )
    }
