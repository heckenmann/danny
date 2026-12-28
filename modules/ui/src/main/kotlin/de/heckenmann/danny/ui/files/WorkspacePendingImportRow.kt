/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.components.ActionIconButton
import kotlinx.coroutines.Job

/** Displays one queued or active local upload without exposing its client path. */
@Composable
internal fun WorkspacePendingImportRow(
    pending: WorkspacePendingImport,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(pending.name, modifier = Modifier.weight(1f), maxLines = 1)
            Text(
                pending.error ?: pending.total?.let { "${formatWorkspaceFileSize(pending.sent)} / ${formatWorkspaceFileSize(it)}" }
                    ?: "Queued",
                maxLines = 1,
            )
            if (pending.error == null) {
                ActionIconButton(Icons.Filled.Close, "Cancel imports", onClick = onCancel)
            } else {
                ActionIconButton(Icons.Filled.Close, "Dismiss failed import", onClick = onDismiss)
            }
        }
        val total = pending.total
        if (total != null && pending.error == null) {
            LinearProgressIndicator(
                progress = { if (total == 0L) 1f else (pending.sent.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun WorkspaceCancelImport(
    importing: Boolean,
    job: Job?,
) {
    if (importing) ActionIconButton(Icons.Filled.Close, "Cancel import", onClick = { job?.cancel() })
}
