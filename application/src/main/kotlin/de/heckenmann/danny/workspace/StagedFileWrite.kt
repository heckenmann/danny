/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest

private const val SHA_256_BYTES = 32

/**
 * Writes into a private, pre-authorized staging directory, never directly into the managed file tree.
 * Calls must be serialized by the owning transfer session. Closing without committing discards the partial.
 */
internal class StagedFileWrite private constructor(
    private val partial: Path,
    private val expectedSize: Long,
) : Closeable {
    private val digest = MessageDigest.getInstance("SHA-256")

    @Volatile
    private var position = 0L
    private var closed = false
    private var cleaned = false

    /** Remaining declared bytes that have not yet been written to the staging volume. */
    val remainingBytes: Long get() = expectedSize - position

    /** Writes one bounded chunk at the acknowledged offset and returns the next acknowledged offset. */
    fun append(
        offset: Long,
        bytes: ByteArray,
    ): Long {
        check(!closed) { "File write session is unavailable" }
        require(offset == position) { "Unexpected file write offset" }
        require(bytes.size in 1..MAX_WORKSPACE_UPLOAD_CHUNK_BYTES) { "Invalid file write chunk size" }
        require(bytes.size <= expectedSize - position) { "File write exceeds the declared length" }
        FileChannel.open(partial, WRITE, NOFOLLOW_LINKS).use { channel ->
            if (channel.size() != position) throw IOException("The staged file changed during the operation")
            val buffer = ByteBuffer.wrap(bytes)
            var cursor = position
            while (buffer.hasRemaining()) {
                val written = channel.write(buffer, cursor)
                if (written <= 0) throw IOException("The staged file could not be written")
                cursor += written
            }
        }
        digest.update(bytes)
        position += bytes.size
        return position
    }

    /** Calls the destination's publication routine only after size and optional checksum validation. */
    fun <T> finish(
        expectedSha256: ByteArray?,
        publish: (Path) -> T,
    ): T = finishWithDigest(expectedSha256) { path, _ -> publish(path) }

    /** Publishes the verified file and its incrementally computed digest. */
    fun <T> finishWithDigest(
        expectedSha256: ByteArray?,
        publish: (Path, ByteArray) -> T,
    ): T {
        check(!closed) { "File write session is unavailable" }
        return use {
            if (expectedSha256 != null) require(expectedSha256.size == SHA_256_BYTES) { "Invalid file checksum" }
            if (position != expectedSize) throw StagedFileWriteException(StagedFileWriteFailure.TRANSFER_INTERRUPTED)
            val actualSha256 = digest.digest()
            if (expectedSha256 != null && !MessageDigest.isEqual(expectedSha256, actualSha256)) {
                throw StagedFileWriteException(StagedFileWriteFailure.CHECKSUM_MISMATCH)
            }
            FileChannel.open(partial, WRITE, NOFOLLOW_LINKS).use { channel ->
                if (channel.size() != expectedSize) throw IOException("The staged file changed during the operation")
                channel.force(true)
            }
            publish(partial, actualSha256)
        }
    }

    override fun close() {
        closed = true
        if (!cleaned) {
            Files.deleteIfExists(partial)
            cleaned = true
        }
    }

    companion object {
        /** Reserves an empty partial on the destination volume when enough space is available. */
        fun open(
            privateDirectory: Path,
            expectedSize: Long,
        ): StagedFileWrite {
            require(expectedSize >= 0) { "Invalid file transfer length" }
            if (expectedSize > Files.getFileStore(privateDirectory).usableSpace) {
                throw StagedFileWriteException(StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE)
            }
            return StagedFileWrite(Files.createTempFile(privateDirectory, ".danny-transfer-", ".part"), expectedSize)
        }
    }
}
