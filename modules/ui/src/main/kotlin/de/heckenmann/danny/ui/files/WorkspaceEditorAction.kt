/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.runtime.Composable
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.workspaceTextEditorFormat
import de.heckenmann.danny.ui.modal.ComposeModalRequester

internal fun requestWorkspaceTextEditor(
    file: WorkspaceFile,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
) {
    modalRequester.request(
        workspaceTextEditorModal(file, workspaceFileService) { saved ->
            setStatus("Saved ${saved.relativePath}")
            refresh()
        },
    )
}

/** Verify visible candidates, including text MIME hints, using the same bounded reader as the tool. */
@Composable
internal fun rememberEditorAvailability(
    file: WorkspaceFile,
    files: WorkspaceFilePort,
): Boolean {
    if (workspaceTextEditorFormat(file.relativePath, file.mimeType) == null) return false
    return androidx.compose.runtime.key(file, files) {
        androidx.compose.runtime
            .produceState(false) {
                value =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            files.readEditorText(file.id).let { true }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                    }
            }.value
    }
}
