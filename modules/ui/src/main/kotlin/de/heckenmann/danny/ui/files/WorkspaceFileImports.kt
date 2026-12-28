/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.components.toUiErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A client-side upload awaiting publication in the displayed workspace. */
internal data class WorkspacePendingImport(
    /** Stable index within the current import batch. */
    val index: Int,
    /** Destination directory relative to the workspace root. */
    val directory: String,
    /** Selected file basename, without its local path. */
    val name: String,
    /** Bytes already sent to the server. */
    val sent: Long = 0,
    /** Total bytes once known. */
    val total: Long? = null,
    /** User-facing failure when publication did not complete. */
    val error: String? = null,
)

/** Publishes a progress snapshot for the matching queued item. */
internal fun updateWorkspacePendingImport(
    pending: List<WorkspacePendingImport>,
    index: Int,
    sent: Long,
    total: Long,
): List<WorkspacePendingImport> = pending.map { if (it.index == index) it.copy(sent = sent, total = total) else it }

/** Preserves a failed item until the user dismisses it. */
internal fun markWorkspaceImportFailed(
    pending: List<WorkspacePendingImport>,
    index: Int,
    error: String,
): List<WorkspacePendingImport> = pending.map { if (it.index == index) it.copy(error = error) else it }

/** Streams selected local files in order and reports partial failures. */
internal suspend fun importWorkspaceFiles(
    selected: List<File>,
    directory: String,
    files: WorkspaceFilePort,
    refresh: suspend () -> Unit,
    onProgress: (Int, Long, Long) -> Unit = { _, _, _ -> },
    onFinished: (Int) -> Unit = {},
    onImported: (WorkspaceFile) -> Unit = {},
    onFailure: (Int, String) -> Unit = { _, _ -> },
    status: (String) -> Unit,
) = coroutineScope {
    var completed = 0
    var failed = 0
    for ((index, file) in selected.withIndex()) {
        val progress = Channel<Pair<Long, Long>>(Channel.CONFLATED)
        val monitor =
            launch {
                for ((sent, total) in progress) {
                    onProgress(index, sent, total)
                    status("Importing ${file.name}… ${sent / 1024 / 1024} / ${total / 1024 / 1024} MiB")
                }
            }
        try {
            val imported =
                withContext(Dispatchers.IO) {
                    files.uploadSelectedWorkspaceFile(directory, file.toPath(), { ensureActive() }) { sent, total ->
                        progress.trySend(
                            sent to total,
                        )
                    }
                }
            monitor.cancel()
            status("Imported ${imported.relativePath}")
            onImported(imported)
            completed++
            onFinished(index)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            monitor.cancel()
            val message = failure.toUiErrorMessage()
            status(message)
            onFailure(index, message)
            failed++
        } finally {
            progress.close()
            monitor.cancel()
        }
    }
    if (completed > 0) refresh()
    status("Imported $completed of ${selected.size} file(s). Failed: $failed.")
}
