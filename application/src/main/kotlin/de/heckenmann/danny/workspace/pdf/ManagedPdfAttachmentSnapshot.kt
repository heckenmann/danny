/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import org.slf4j.LoggerFactory
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.HexFormat

/** Holds one private, bounded copy of an already authorized PDF revision. Not an OS sandbox. */
internal class ManagedPdfAttachmentSnapshot private constructor(
    private val directory: Path,
    /** Revision of the copied contents; an attachment index is valid only for this revision. */
    val revision: String,
) : AutoCloseable {
    /** Application-generated path for the parser worker, never part of a tool response. */
    val workerInput: Path = directory.resolve(SNAPSHOT_NAME)

    /** Reject a stale revision or invalid ordinal before starting a parser or returning any bytes. */
    fun requireSelection(
        expectedRevision: String,
        selectionIndex: Int,
    ) {
        if (expectedRevision != revision) throw IOException("The PDF changed; list its attachments again")
        if (selectionIndex < 0) throw IOException("Invalid PDF attachment selection")
    }

    private var worker: Process? = null
    private var closed = false

    /** Keep the staging file alive for the process even if the request times out. */
    @Synchronized
    fun startWorker(launch: (Path) -> Process): Process {
        check(!closed) { "PDF attachment snapshot is closed" }
        check(worker?.isAlive != true) { "PDF attachment worker is still active" }
        return launch(workerInput).also { worker = it }
    }

    /** Releases a private snapshot immediately, or when the last parser actually exits. */
    @Synchronized
    override fun close() {
        if (closed) return
        val active = worker
        if (active == null || !active.isAlive) {
            deleteStaging()
        } else {
            active.onExit().thenRun {
                try {
                    deleteStaging()
                } catch (_: IOException) {
                    logger.warn("Could not remove a staged PDF attachment snapshot")
                }
            }
        }
        closed = true
    }

    private fun deleteStaging() {
        Files.deleteIfExists(workerInput)
        Files.deleteIfExists(directory)
    }

    companion object {
        private val logger = LoggerFactory.getLogger(ManagedPdfAttachmentSnapshot::class.java)
        private const val SNAPSHOT_NAME = "snapshot.pdf"
        private const val MAX_SOURCE_BYTES = 32L * 1024 * 1024

        /** Takes ownership of [read] and copies its stable revision into application-owned [staging]. */
        fun stage(
            read: FileContentRead,
            staging: Path,
        ): ManagedPdfAttachmentSnapshot {
            var created: Path? = null
            return try {
                read.use { source ->
                    val size = source.sizeBytes
                    if (size !in 1..MAX_SOURCE_BYTES) throw IOException("The PDF exceeds the supported attachment source size")
                    val directory = Files.createTempDirectory(staging, "pdf-attachments-")
                    created = directory
                    ManagedPdfAttachmentSnapshot(directory, copy(source, size, directory.resolve(SNAPSHOT_NAME)))
                }
            } catch (failure: Exception) {
                val directory = created
                if (directory != null) {
                    try {
                        Files.deleteIfExists(directory.resolve(SNAPSHOT_NAME))
                        Files.deleteIfExists(directory)
                    } catch (cleanup: IOException) {
                        failure.addSuppressed(cleanup)
                    }
                }
                throw failure
            }
        }

        private fun copy(
            source: FileContentRead,
            size: Long,
            snapshot: Path,
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newOutputStream(snapshot, WRITE, CREATE_NEW, NOFOLLOW_LINKS).use { output ->
                var offset = 0L
                while (offset < size) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF attachment staging cancelled")
                    val limit = minOf(size - offset, MAX_FILE_CONTENT_RANGE_BYTES.toLong()).toInt()
                    val bytes = source.readRange(offset, limit)
                    if (bytes.isEmpty() || bytes.size > limit) throw IOException("Invalid PDF attachment source range")
                    output.write(bytes)
                    digest.update(bytes)
                    offset += bytes.size
                }
            }
            return HexFormat.of().formatHex(digest.digest())
        }
    }
}
