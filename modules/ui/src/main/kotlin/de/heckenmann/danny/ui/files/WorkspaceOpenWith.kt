/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.requestConfirmation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Offers a confirmed file action only when a desktop application chooser is available. */
@Composable
internal fun rememberWorkspaceOpenWith(
    files: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    setStatus: (String) -> Unit,
): ((WorkspaceFile) -> Unit)? {
    val application = LocalWorkspaceExternalApplication.current ?: return null
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(setStatus)
    var busy by remember(files) { mutableStateOf(false) }
    return { file ->
        if (!busy) {
            modalRequester.requestConfirmation(
                ComposeConfirmationModal(
                    title = "Open a copy with another app?",
                    message =
                        "Danny will download a temporary copy. Edits won’t change the workspace file. " +
                            "Use Save As in the other app to keep your changes.",
                    confirmDescription = "Choose application",
                ) {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                report("Preparing a local copy…")
                                report(files.openWorkspaceCopy(file, modalRequester, application).message)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                report("Could not open this workspace file in another app.")
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        }
    }
}

/** Holds the staging cleanup boundary across coroutine cancellation and the native chooser. */
internal suspend fun WorkspaceFilePort.openWorkspaceCopy(
    file: WorkspaceFile,
    modalRequester: ComposeModalRequester,
    application: WorkspaceExternalApplication,
): WorkspaceExternalOpenResult =
    withContext(Dispatchers.IO) {
        val copy = prepareExternalWorkspaceCopy(file) { ensureActive() }
        var opened = false
        try {
            ensureActive()
            application.chooseAndOpen(copy.file, modalRequester).also { opened = it == WorkspaceExternalOpenResult.OPENED }
        } finally {
            if (!opened) copy.close()
        }
    }

private val WorkspaceExternalOpenResult.message: String
    get() =
        when (this) {
            WorkspaceExternalOpenResult.OPENED -> "Opened a temporary copy. Use Save As in the other app to keep edits."
            WorkspaceExternalOpenResult.CANCELLED -> "Open with cancelled."
            WorkspaceExternalOpenResult.NO_COMPATIBLE_APPLICATION -> "No compatible application is available."
        }
