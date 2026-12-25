/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.WorkspaceFilePort
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/** Toolkit-neutral per-revision document adapter for the desktop viewer (UC-0000164). */
internal class PdfManagedDocument private constructor(
    private val session: PdfWorkerSession,
    /** Page sizes in document order, independent of the current zoom. */
    override val pages: List<PdfPageSize>,
) : PdfViewerDocument {
    private val cache = PdfTileCache()
    private val renderLock = Any()
    private val closed = AtomicBoolean()

    /** Returns a bounded tile, rasterizing only on a cache miss. This operation blocks. */
    override fun render(request: PdfTileRequest): ByteArray =
        synchronized(renderLock) {
            checkOpen()
            require(request.pageIndex in pages.indices) { "PDF page does not exist" }
            val pixels =
                cache[request] ?: session.render(request, TIMEOUT_MILLIS).also { pixels ->
                    checkOpen()
                    cache.put(request, pixels)
                    if (closed.get()) cache.clear()
                }
            checkOpen()
            pixels.copyOf()
        }

    /** Stops any render without waiting on the rendering lock and discards cached images. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            session.close()
        } finally {
            cache.clear()
        }
    }

    private fun checkOpen() = check(!closed.get()) { "PDF document is closed" }

    companion object {
        private const val TIMEOUT_MILLIS = 12_000L

        /** Acquires just one existing managed-file read ticket. Call from a background thread. */
        fun open(
            files: WorkspaceFilePort,
            fileId: String,
            stagingDirectory: Path,
            launcher: PdfWorkerLauncher,
        ): PdfManagedDocument {
            val session = PdfWorkerSession(PdfSnapshotLease.stage(files, fileId, stagingDirectory), launcher)
            return try {
                PdfManagedDocument(session, session.metadata(TIMEOUT_MILLIS))
            } catch (failure: Exception) {
                session.close()
                throw failure
            }
        }
    }
}
