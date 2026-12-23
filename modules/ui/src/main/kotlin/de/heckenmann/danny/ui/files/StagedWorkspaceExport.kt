/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import java.io.Closeable
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

private const val EXPORT_CHUNK_BYTES = 256 * 1024
private const val EXPORT_PROGRESS_BYTES = 4L * 1024 * 1024

/** Copies managed content to a user-selected new local file. Call on an I/O dispatcher. */
internal fun WorkspaceFilePort.exportToNewLocalFile(
    fileId: String,
    destination: Path,
    ensureActive: () -> Unit,
    onProgress: (written: Long, total: Long) -> Unit,
) = stagedWorkspaceExport(
    destination,
    { openFileRead(fileId) },
    ::readFileRange,
    ::closeFileRead,
    ensureActive,
    onProgress,
)

/** Writes one bounded range at a time and publishes only a completed local file. */
internal fun stagedWorkspaceExport(
    destination: Path,
    open: () -> WorkspaceFileRead,
    read: (String, Long, Int) -> ByteArray,
    close: (String) -> Unit,
    ensureActive: () -> Unit,
    onProgress: (Long, Long) -> Unit,
) {
    val target = destination.toAbsolutePath()
    val directory = requireNotNull(target.parent) { "A destination file is required." }
    ensureActive()
    val partial = Files.createTempFile(directory, ".danny-transfer-", ".part")
    Closeable { Files.deleteIfExists(partial) }.use {
        val ticket = open()
        Closeable { close(ticket.sessionId) }.use {
            val total = ticket.sizeBytes
            require(total >= 0) { "Invalid workspace file size." }
            val space = Files.getFileStore(directory).usableSpace
            if (space > 0 && total > space) throw IOException("Not enough free space for the workspace export.")
            copyWorkspaceRanges(partial, ticket, read, ensureActive, onProgress)
        }
        ensureActive()
        // Atomic new directory entry, even with a concurrent creator. Fail closed on file systems without hard links.
        publishWorkspaceExport(target, partial)
    }
}

/** The chosen destination cannot safely publish a new file without replacing an existing entry. */
internal class WorkspaceExportPublicationException(
    cause: Exception,
) : IOException("Workspace export publication unavailable", cause)

private fun publishWorkspaceExport(
    target: Path,
    partial: Path,
) {
    try {
        Files.createLink(target, partial)
    } catch (failure: FileAlreadyExistsException) {
        throw failure
    } catch (failure: UnsupportedOperationException) {
        throw WorkspaceExportPublicationException(failure)
    } catch (failure: IOException) {
        throw WorkspaceExportPublicationException(failure)
    }
}

private fun copyWorkspaceRanges(
    partial: Path,
    ticket: WorkspaceFileRead,
    read: (String, Long, Int) -> ByteArray,
    ensureActive: () -> Unit,
    onProgress: (Long, Long) -> Unit,
) {
    val total = ticket.sizeBytes
    var offset = 0L
    var reported = 0L
    onProgress(offset, total)
    Files.newOutputStream(partial).use { output ->
        while (offset < total) {
            ensureActive()
            val requested = minOf(EXPORT_CHUNK_BYTES.toLong(), total - offset).toInt()
            val chunk = read(ticket.sessionId, offset, requested)
            if (chunk.isEmpty() || chunk.size > requested) throw IOException("Invalid workspace export range.")
            ensureActive()
            output.write(chunk)
            offset += chunk.size
            if (offset == total || offset - reported >= EXPORT_PROGRESS_BYTES) {
                onProgress(offset, total)
                reported = offset
            }
        }
        ensureActive()
        if (read(ticket.sessionId, offset, 1).isNotEmpty()) throw IOException("Workspace file changed during export.")
    }
}
