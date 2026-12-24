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
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.FileAlreadyExistsException

/** Controls the single native Save As operation allowed per Files panel. */
internal data class WorkspaceSaveAs(
    /** Opens the native destination chooser while no export is active. */
    val open: ((WorkspaceFile) -> Unit)?,
    /** Cancels the active transfer, if any. */
    val cancel: (() -> Unit)?,
)

/** Opens a native save dialog and streams the selected workspace file to a new local file. */
@Composable
internal fun rememberWorkspaceSaveAs(
    files: WorkspaceFilePort,
    setStatus: (String) -> Unit,
): WorkspaceSaveAs {
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(setStatus)
    var selectedFile by remember { mutableStateOf<WorkspaceFile?>(null) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    val saver =
        rememberFileSaverLauncher(
            FileKitDialogSettings.createDefault(),
            onError = {
                selectedFile = null
                report("Could not open the save dialog.")
            },
        ) { target: PlatformFile? ->
            val file = selectedFile
            selectedFile = null
            if (target != null && file != null) {
                exportJob =
                    scope.launch {
                        try {
                            exportWorkspaceFile(files, file, target) { report(it) }
                        } finally {
                            exportJob = null
                        }
                    }
            }
        }
    return WorkspaceSaveAs(
        open =
            if (selectedFile == null && exportJob == null) {
                { file ->
                    val name = file.relativePath.substringAfterLast('/')
                    val extension =
                        name
                            .substringAfterLast(
                                '.',
                                "",
                            ).takeIf { it.isNotBlank() && name.substringBeforeLast('.').isNotEmpty() }
                    selectedFile = file
                    saver.launch(
                        suggestedName = if (extension == null) name else name.substringBeforeLast('.'),
                        defaultExtension = extension,
                    )
                }
            } else {
                null
            },
        cancel =
            exportJob?.let { job ->
                {
                    job.cancel()
                    report("Cancelling export…")
                }
            },
    )
}

private suspend fun CoroutineScope.exportWorkspaceFile(
    files: WorkspaceFilePort,
    file: WorkspaceFile,
    target: PlatformFile,
    report: (String) -> Unit,
) {
    val progress = Channel<Pair<Long, Long>>(Channel.CONFLATED)
    val monitor =
        launch {
            for ((sent, total) in progress) {
                report("Exporting… ${sent / 1_048_576} / ${total / 1_048_576} MiB")
            }
        }
    try {
        withContext(Dispatchers.IO) {
            files.exportToNewLocalFile(file.id, target.file.toPath(), { ensureActive() }) { sent, total ->
                progress.trySend(sent to total)
            }
        }
        monitor.cancel()
        report("Exported ${file.relativePath}")
    } catch (cancelled: CancellationException) {
        monitor.cancel()
        report("Export cancelled.")
        throw cancelled
    } catch (_: FileAlreadyExistsException) {
        monitor.cancel()
        report("A file already exists at the destination. Choose a new name.")
    } catch (_: WorkspaceExportPublicationException) {
        monitor.cancel()
        report("Could not save safely here. Choose a writable drive that supports hard links, such as NTFS, APFS, or ext4.")
    } catch (_: Exception) {
        monitor.cancel()
        report("Could not export the file. Check free space and try another destination.")
    } finally {
        progress.close()
        monitor.cancel()
    }
}
