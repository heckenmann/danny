/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

/** Staged copy of a verified workspace revision. Its path is for the trusted worker launcher only. */
internal class PdfSnapshotLease private constructor(
    private val directory: Path,
) : AutoCloseable {
    /** Generated location, independent of the source name and workspace path. */
    val workerInput: Path = directory.resolve("snapshot.pdf")

    /** Close only after all worker processes that use this lease have exited. */
    override fun close() {
        Files.deleteIfExists(workerInput)
        Files.deleteIfExists(directory)
    }

    companion object {
        private const val MAX_BYTES = 32L * 1024 * 1024

        /** The staging directory must be application-owned and inaccessible to other users. */
        fun stage(
            workspace: WorkspaceFilePort,
            fileId: String,
            stagingDirectory: Path,
        ): PdfSnapshotLease {
            val lease = PdfSnapshotLease(Files.createTempDirectory(stagingDirectory, "pdf-"))
            try {
                checkInterrupted()
                val ticket = workspace.openFileRead(fileId)
                AutoCloseable { workspace.closeFileRead(ticket.sessionId) }.use {
                    lease.copySnapshot(workspace, ticket)
                }
                checkInterrupted()
                return lease
            } catch (failure: Exception) {
                try {
                    lease.close()
                } catch (cleanup: IOException) {
                    failure.addSuppressed(cleanup)
                }
                throw failure
            }
        }

        private fun checkInterrupted() {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF snapshot staging was interrupted")
        }
    }

    private fun copySnapshot(
        workspace: WorkspaceFilePort,
        ticket: WorkspaceFileRead,
    ) {
        if (ticket.sizeBytes !in 1..MAX_BYTES) throw IOException("PDF snapshot size is outside the supported range")
        Files.newOutputStream(workerInput, WRITE, CREATE_NEW, NOFOLLOW_LINKS).use { output ->
            var offset = 0L
            while (offset < ticket.sizeBytes) {
                checkInterrupted()
                val limit = minOf(ticket.sizeBytes - offset, MAX_FILE_CONTENT_RANGE_BYTES.toLong()).toInt()
                val chunk = workspace.readFileRange(ticket.sessionId, offset, limit)
                if (chunk.isEmpty() || chunk.size > limit) throw IOException("Invalid PDF snapshot range")
                output.write(chunk)
                offset += chunk.size
            }
        }
    }
}
