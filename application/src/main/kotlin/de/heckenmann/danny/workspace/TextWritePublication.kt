/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.TextFileWriteIntent
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ

/** Publishes text under an explicit destination precondition without clobbering a competing entry. */
internal class TextWritePublication(
    private val target: TextWriteTarget,
) {
    /** Handles both write intents at the filesystem owner without a legacy overwrite fallback. */
    fun <T> publish(
        content: String,
        maximumBytes: Int,
        intent: TextFileWriteIntent,
        persist: (Path) -> T,
    ): T =
        when (intent) {
            TextFileWriteIntent.CreateOnly -> create(content, maximumBytes, persist)
            is TextFileWriteIntent.Replace -> replace(content, maximumBytes, intent.expectedSha256, persist)
        }

    /** Stage complete content on the destination volume and publish only to an absent path. */
    fun <T> create(
        content: String,
        maximumBytes: Int,
        persist: (Path) -> T,
    ): T {
        val bytes = encodeText(content, maximumBytes)
        return target.withWriteLock { destination ->
            if (Files.exists(destination, NOFOLLOW_LINKS)) throw createConflict()
            WorkspaceStagingLease.create(destination.parent).use { lease ->
                StagedFileWrite.open(lease.directory, bytes.size.toLong()).use { staged ->
                    appendText(staged, bytes)
                    staged.finish(null) { partial ->
                        require(target.resolve() == destination) { "WRITE_CONFLICT: document location changed" }
                        try {
                            publishStagedWorkspaceFile(partial, destination, persist)
                        } catch (_: FileAlreadyExistsException) {
                            throw createConflict()
                        }
                    }
                }
            }
        }
    }

    /** Replaces exactly the observed revision without overwriting a competing directory entry. */
    fun <T> replace(
        content: String,
        maximumBytes: Int,
        expectedSha256: String,
        persist: (Path) -> T,
    ): T {
        val bytes = encodeText(content, maximumBytes)
        return target.withWriteLock { destination ->
            verifyRevision(destination, maximumBytes, expectedSha256)
            require(Files.isWritable(destination)) { "ACCESS_DENIED: destination is not writable" }
            WorkspaceStagingLease.create(destination.parent).use { lease ->
                StagedFileWrite.open(lease.directory, bytes.size.toLong()).use { staged ->
                    appendText(staged, bytes)
                    staged.finish(null) { partial ->
                        require(target.resolve() == destination) { "WRITE_CONFLICT: document location changed" }
                        withDisplacedWorkspaceFile(destination, lease.directory, target::resolve) { original ->
                            verifyRevision(original, maximumBytes, expectedSha256)
                            require(Files.isWritable(original)) { "ACCESS_DENIED: destination is not writable" }
                            preserveTextReplacementAccess(original, partial)
                            require(target.resolve() == destination) { "WRITE_CONFLICT: document location changed" }
                            publishStagedWorkspaceFile(partial, destination, persist)
                        }
                    }
                }
            }
        }
    }

    private fun verifyRevision(
        path: Path,
        maximumBytes: Int,
        expectedSha256: String,
    ) {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw missingDocument()
        val actual =
            try {
                readRevision(path, maximumBytes)
            } catch (_: NoSuchFileException) {
                throw missingDocument()
            }
        require(actual == expectedSha256) { "WRITE_CONFLICT: read the current document before replacing it" }
    }

    private fun readRevision(
        path: Path,
        maximumBytes: Int,
    ): String =
        FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
            val size = channel.size()
            require(size in 0..maximumBytes.toLong()) { "WRITE_CONFLICT: document exceeds the replace limit" }
            val buffer = ByteBuffer.allocate(size.toInt() + 1)
            while (buffer.hasRemaining() && channel.read(buffer) > 0) {
                // Fill the bounded snapshot, including one byte to detect growth.
            }
            require(buffer.position().toLong() == size) { "WRITE_CONFLICT: document changed while reading" }
            textContentDigest(buffer.array().copyOf(size.toInt()))
        }

    private fun missingDocument(): IllegalArgumentException = IllegalArgumentException("WRITE_CONFLICT: expected document is unavailable")

    private fun encodeText(
        content: String,
        maximumBytes: Int,
    ): ByteArray {
        require(maximumBytes in 1 until Int.MAX_VALUE) { "Invalid text write limit" }
        require(content.length <= maximumBytes) { "FILE_TOO_LARGE: text exceeds the write limit" }
        return content.encodeToByteArray(throwOnInvalidSequence = true).also {
            require(it.size <= maximumBytes) { "FILE_TOO_LARGE: text exceeds the write limit" }
        }
    }

    private fun appendText(
        staged: StagedFileWrite,
        bytes: ByteArray,
    ) {
        var offset = 0
        while (offset < bytes.size) {
            val end = offset + minOf(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES, bytes.size - offset)
            staged.append(offset.toLong(), bytes.copyOfRange(offset, end))
            offset = end
        }
    }

    private fun createConflict(): IllegalArgumentException =
        IllegalArgumentException("WRITE_CONFLICT: destination already exists; read its current revision or choose a new path")
}
