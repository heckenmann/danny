/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.skills

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.heckenmann.danny.protocol.SkillDocument
import de.heckenmann.danny.ui.components.ComposeMarkdown
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton

/** Renders a read-only skill document with copy, edit, and delete actions. */
@Composable
internal fun SkillDetail(
    document: SkillDocument,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalDialogLayout(
        body = {
            Text(
                (if (document.summary.imported) "Imported folder · " else "") +
                    "Revision ${document.summary.revision} · ${document.summary.readCount} model reads" +
                    (document.summary.lastReadAt?.let { " · last read $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SelectionContainer {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ComposeMarkdown(document.content)
                }
            }
        },
        footer = {
            modalSecondaryButton("Copy Markdown", icon = Icons.Filled.ContentCopy, onClick = onCopy)
            if (document.summary.imported) {
                Text("To update, import the skill folder again.")
            } else {
                modalSecondaryButton("Edit skill", icon = Icons.Filled.Edit, onClick = onEdit)
                modalSecondaryButton("Delete skill", icon = Icons.Filled.Delete, onClick = onDelete)
            }
            modalPrimaryButton("Close", icon = Icons.Filled.Close, onClick = onDismiss)
        },
    )
}
