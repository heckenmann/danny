/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/** A trusted adapter must provide the isolated native worker, never a document-supplied command. */
internal fun interface PdfWorkerLauncher {
    /** Starts a single child with binary stdin/stdout pipes and no captured stderr. */
    fun start(snapshot: Path): Process

    /** Releases launcher-owned resources after every worker for this snapshot has exited. */
    fun close(snapshot: Path) = Unit
}

/** Owns one staged file; its lifetime extends through the last worker's actual exit. */
internal class PdfWorkerSession(
    private val lease: PdfSnapshotLease,
    private val launcher: PdfWorkerLauncher,
) : AutoCloseable {
    private val lock = Any()
    private var active: Process? = null
    private var closed = false
    private val cleanup = CompletableFuture<Unit>()

    /** Completes after snapshot deletion, or records the cleanup failure. */
    val released: CompletionStage<Unit> get() = cleanup.minimalCompletionStage()

    /** Reads page geometry on a background caller thread. */
    fun metadata(timeoutMillis: Long): List<PdfPageSize> = withWorker { PdfWorkerTransport.metadata(it, timeoutMillis) }

    /** Renders a bounded tile on a background caller thread. */
    fun render(
        request: PdfTileRequest,
        timeoutMillis: Long,
    ): ByteArray = withWorker { PdfWorkerTransport.render(it, request, timeoutMillis) }

    /** Rejects new requests and schedules cleanup after cancellation completes. */
    override fun close() {
        val worker =
            synchronized(lock) {
                if (closed) return
                closed = true
                active
            }
        if (worker == null || !worker.isAlive) {
            removeSnapshot()
        } else {
            worker.onExit().whenComplete { _, failure ->
                if (failure == null) removeSnapshot() else cleanup.completeExceptionally(failure)
            }
            worker.destroyForcibly()
        }
    }

    private fun <T> withWorker(action: (Process) -> T): T {
        val worker =
            synchronized(lock) {
                check(!closed) { "PDF render session is closed" }
                check(active?.isAlive != true) { "PDF render session already has a running worker" }
                launcher.start(lease.workerInput).also { active = it }
            }
        return try {
            action(worker)
        } finally {
            synchronized(lock) {
                if (active === worker && !worker.isAlive) active = null
            }
        }
    }

    private fun removeSnapshot() {
        var failure: Exception? = null
        try {
            launcher.close(lease.workerInput)
        } catch (closeFailure: Exception) {
            failure = closeFailure
        }
        try {
            lease.close()
        } catch (leaseFailure: Exception) {
            if (failure == null) failure = leaseFailure else failure.addSuppressed(leaseFailure)
        }
        if (failure == null) cleanup.complete(Unit) else cleanup.completeExceptionally(failure)
    }
}
