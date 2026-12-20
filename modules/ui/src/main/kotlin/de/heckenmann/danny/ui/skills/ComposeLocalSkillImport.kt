/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.skills

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.LocalSkillBundle
import de.heckenmann.danny.protocol.LocalSkillImportPort
import de.heckenmann.danny.protocol.LocalSkillPreview
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberDirectoryPickerLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens the native folder picker and requires confirmation of the exact snapshot shown in the preview. */
@Composable
internal fun rememberLocalSkillImport(
    port: LocalSkillImportPort,
    modalRequester: ComposeModalRequester,
    onStatus: (String) -> Unit,
    onImported: (String) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    var working by remember(port) { mutableStateOf(false) }
    var pending by remember(port) { mutableStateOf<LocalSkillBundle?>(null) }

    fun showPreview(preview: LocalSkillPreview) {
        val replacing = preview.existingImport != null
        val title = if (replacing) "Replace imported skill" else "Import skill"
        modalRequester.request(
            ComposeContentModal(title = title, onDismiss = { pending = null }) { dismiss ->
                LocalSkillImportPreviewDialog(
                    preview = preview,
                    onCancel = {
                        pending = null
                        dismiss()
                    },
                    onConfirm = confirm@{
                        val snapshot = pending ?: return@confirm
                        pending = null
                        working = true
                        dismiss()
                        scope.launch {
                            try {
                                onStatus("Importing skill…")
                                onImported(port.confirm(snapshot, preview.fingerprint, preview.existingImport))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                onStatus("Unable to import skill: ${failure.message.orEmpty()}")
                            } finally {
                                working = false
                            }
                        }
                    },
                )
            },
        )
    }

    val picker =
        rememberDirectoryPickerLauncher { selected: PlatformFile? ->
            val selectedFolder = selected?.file ?: return@rememberDirectoryPickerLauncher
            if (working || pending != null) return@rememberDirectoryPickerLauncher
            working = true
            scope.launch {
                try {
                    onStatus("Reading skill folder…")
                    val snapshot = withContext(Dispatchers.IO) { readLocalSkillFolder(selectedFolder.toPath()) }
                    val preview = port.preview(snapshot)
                    pending = snapshot
                    showPreview(preview)
                    onStatus("Skill preview ready.")
                } catch (cancelled: CancellationException) {
                    pending = null
                    throw cancelled
                } catch (failure: Exception) {
                    pending = null
                    onStatus("Unable to preview skill: ${failure.message.orEmpty()}")
                } finally {
                    working = false
                }
            }
        }
    return {
        if (!working && pending == null) picker.launch()
    }
}

@Composable
private fun LocalSkillImportPreviewDialog(
    preview: LocalSkillPreview,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    ModalDialogLayout(
        body = {
            Text(preview.name)
            Text(preview.description)
            Text("${preview.entryCount} files and folders · ${preview.totalBytes} bytes")
            if (preview.existingImport != null) Text("This replaces the current imported copy in this workspace.")
        },
        footer = {
            modalSecondaryButton("Cancel", onClick = onCancel)
            modalPrimaryButton(if (preview.existingImport == null) "Import" else "Replace", onClick = onConfirm)
        },
    )
}
