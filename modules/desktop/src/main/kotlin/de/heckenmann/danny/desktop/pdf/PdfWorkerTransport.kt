/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Runs one framed transaction against a started single-process renderer. Not an OS sandbox. */
internal object PdfWorkerTransport {
    /**
     * Takes ownership of [worker], which must use stdin/stdout pipes and discard stderr.
     * The deadline covers the exchange and exit; interruption cancels the exchange and kills the worker.
     */
    fun render(
        worker: Process,
        request: PdfTileRequest,
        timeoutMillis: Long,
    ): ByteArray = transact(worker, timeoutMillis, { PdfRenderFrame.writeRequest(it, request) }, { PdfRenderFrame.readReply(it, request) })

    /** Reads all bounded page dimensions without rasterizing pages. */
    fun metadata(
        worker: Process,
        timeoutMillis: Long,
    ): List<PdfPageSize> = transact(worker, timeoutMillis, PdfMetadataFrame::writeRequest, PdfMetadataFrame::readReply)

    private fun <T> transact(
        worker: Process,
        timeoutMillis: Long,
        writeRequest: (DataOutputStream) -> Unit,
        readReply: (DataInputStream) -> T,
    ): T {
        var transaction: FutureTask<T>? = null
        var transactionFailure: Throwable? = null
        try {
            require(timeoutMillis > 0) { "Invalid PDF worker timeout" }
            val exchange = FutureTask { exchange(worker, writeRequest, readReply) }
            transaction = exchange
            Thread.ofVirtual().name("danny-pdf-worker-io").start(exchange)
            return exchange.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (failure: Throwable) {
            val cause =
                when (failure) {
                    is TimeoutException -> IOException("PDF worker exceeded its deadline")
                    is ExecutionException -> failure.cause ?: failure
                    else -> failure
                }
            transactionFailure = cause
            throw cause
        } finally {
            try {
                // Kill before cancelling pipe I/O; closing a pipe from this thread can block.
                if (worker.isAlive) worker.destroyForcibly()
            } catch (cleanup: Exception) {
                val cause = transactionFailure ?: throw cleanup
                cause.addSuppressed(cleanup)
            } finally {
                transaction?.cancel(true)
            }
        }
    }

    private fun <T> exchange(
        worker: Process,
        writeRequest: (DataOutputStream) -> Unit,
        readReply: (DataInputStream) -> T,
    ): T {
        DataInputStream(worker.inputStream).use { reply ->
            DataOutputStream(worker.outputStream).use(writeRequest)
            val result = readReply(reply)
            if (worker.waitFor() != 0) throw IOException("PDF worker did not exit successfully")
            return result
        }
    }
}
