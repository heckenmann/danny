/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Renders the Canvas-specific auto-open preference with a cancelable save draft. */
@Composable
internal fun CanvasSettingsContent(
    settingsPort: SettingsPort,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var draft by remember(settingsPort) { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(settingsPort) {
        runCatching { settingsPort.snapshotAsync().autoOpenCanvasOnModelDraw }
            .onSuccess { draft = it }
            .onFailure { error = it.toUiErrorMessage() }
    }

    ModalDialogLayout(
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("Canvas auto-open setting"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = draft ?: true,
                        onCheckedChange = { draft = it },
                        enabled = draft != null && !busy,
                        modifier = Modifier.testTag("Canvas auto-open checkbox"),
                    )
                    Text("Open Canvas automatically when the model draws", color = MaterialTheme.colorScheme.onSurface)
                }
                Text(
                    "Canvas opens after the model changes visible drawing content. You can always open it from the workspace.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        footer = {
            modalSecondaryButton(label = "Cancel", enabled = !busy, onClick = dismiss)
            modalPrimaryButton(
                label = if (busy) "Saving…" else "Save",
                enabled = draft != null && !busy,
                onClick = {
                    val value = draft ?: return@modalPrimaryButton
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                settingsPort.saveSection(
                                    SettingsSection.CANVAS,
                                    SettingsSnapshot(autoOpenCanvasOnModelDraw = value),
                                )
                            }
                            dismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.toUiErrorMessage()
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        },
    )
}
