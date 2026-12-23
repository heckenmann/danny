/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

private const val UPLOAD_PROGRESS_BYTES = 4L * 1024 * 1024

/** Reads a selected local file on an I/O dispatcher; only bounded binary chunks cross the workspace port. */
internal fun WorkspaceFilePort.uploadSelectedWorkspaceFile(
    directory: String,
    source: Path,
    ensureActive: () -> Unit,
    onProgress: (sent: Long, total: Long) -> Unit,
): WorkspaceFile {
    ensureActive()
    val path = source.toRealPath()
    val initial = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    require(initial.isRegularFile) { "Select a regular file to import." }
    val session = beginFileUpload(directory, source.fileName.toString(), initial.size())
    try {
        val hash =
            FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
                requireUnchangedUploadSource(source, path, channel, initial)
                writeWorkspaceChunks(session, channel, initial.size(), ensureActive, onProgress).also {
                    requireUnchangedUploadSource(source, path, channel, initial)
                }
            }
        ensureActive()
        return finishFileUpload(session, hash)
    } catch (failure: Exception) {
        try {
            abortFileUpload(session)
        } catch (cleanupFailure: Exception) {
            if (cleanupFailure !== failure) failure.addSuppressed(cleanupFailure)
        }
        throw failure
    }
}

private fun WorkspaceFilePort.writeWorkspaceChunks(
    session: String,
    channel: FileChannel,
    size: Long,
    ensureActive: () -> Unit,
    onProgress: (Long, Long) -> Unit,
): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteBuffer.allocate(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)
    var offset = 0L
    var reported = 0L
    onProgress(offset, size)
    while (offset < size) {
        ensureActive()
        buffer.clear()
        val maximum = minOf(buffer.capacity().toLong(), size - offset).toInt()
        buffer.limit(maximum)
        val count = channel.read(buffer)
        if (count <= 0) throw IOException("The selected file changed or could not be read.")
        ensureActive()
        val bytes = buffer.array().copyOf(count)
        val next = appendFileUpload(session, offset, bytes)
        ensureActive()
        if (next != offset + count) throw IOException("The workspace did not acknowledge the expected file bytes.")
        digest.update(bytes)
        offset = next
        if (offset == size || offset - reported >= UPLOAD_PROGRESS_BYTES) {
            onProgress(offset, size)
            reported = offset
        }
    }
    return digest.digest()
}

private fun requireUnchangedUploadSource(
    selected: Path,
    path: Path,
    channel: FileChannel,
    initial: BasicFileAttributes,
) {
    val current = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    if (
        selected.toRealPath() != path ||
        !current.isRegularFile ||
        current.fileKey() != initial.fileKey() ||
        current.creationTime() != initial.creationTime() ||
        current.lastModifiedTime() != initial.lastModifiedTime() ||
        current.size() != initial.size() ||
        channel.size() != initial.size()
    ) {
        throw IOException("The selected file changed during import.")
    }
}
