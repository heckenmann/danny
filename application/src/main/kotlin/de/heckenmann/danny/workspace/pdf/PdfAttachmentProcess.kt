/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Owns one attachment parser child per request; the launcher must supply a restricted, private environment. */
internal class PdfAttachmentProcess(
    private val launch: (Path) -> Process,
    private val timeoutMillis: Long = 10_000,
) {
    init {
        require(timeoutMillis > 0) { "Invalid PDF attachment worker deadline" }
    }

    /** Reads metadata from a caller-owned immutable workspace snapshot. */
    fun list(snapshot: Path): List<PdfAttachmentInfo> =
        PdfAttachmentFrames.decodeList(exchange(null, PdfAttachmentFrames.MAX_LIST_FRAME_BYTES) { launch(snapshot) })

    /** Reads a single selected attachment from the same immutable snapshot used to list its index. */
    fun read(
        snapshot: Path,
        index: Int,
    ): ByteArray = PdfAttachmentFrames.decodeBody(exchange(index, PdfAttachmentFrames.MAX_BODY_FRAME_BYTES) { launch(snapshot) })

    /** Lists a private managed snapshot without releasing its staging while the worker is alive. */
    fun list(snapshot: ManagedPdfAttachmentSnapshot): List<PdfAttachmentInfo> =
        PdfAttachmentFrames.decodeList(
            exchange(null, PdfAttachmentFrames.MAX_LIST_FRAME_BYTES) { snapshot.startWorker(launch) },
        )

    /** Validates the selected revision before launching a worker for a managed snapshot. */
    fun read(
        snapshot: ManagedPdfAttachmentSnapshot,
        expectedRevision: String,
        index: Int,
    ): ByteArray {
        snapshot.requireSelection(expectedRevision, index)
        return PdfAttachmentFrames.decodeBody(
            exchange(index, PdfAttachmentFrames.MAX_BODY_FRAME_BYTES) { snapshot.startWorker(launch) },
        )
    }

    private fun exchange(
        index: Int?,
        maxReplyBytes: Int,
        start: () -> Process,
    ): ByteArray {
        val request = PdfAttachmentFrames.request(index)
        val child = start()
        val transaction = FutureTask { readResponse(child, request, maxReplyBytes) }
        try {
            // Drain the capped reply concurrently with waiting for the deadline, not after process exit.
            Thread.ofVirtual().name("danny-pdf-attachment-io").start(transaction)
            return transaction.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            throw IOException("PDF attachment worker exceeded its deadline")
        } catch (failure: ExecutionException) {
            throw failure.cause ?: failure
        } finally {
            // Terminating first allows the pipe reader to unwind even after timeout or interruption.
            if (child.isAlive) child.destroyForcibly()
            transaction.cancel(true)
        }
    }

    private fun readResponse(
        child: Process,
        request: ByteArray,
        maxReplyBytes: Int,
    ): ByteArray {
        child.outputStream.use { it.write(request) }
        return child.inputStream.use { stdout ->
            val response = stdout.readNBytes(maxReplyBytes + 1)
            if (response.size > maxReplyBytes) throw IOException("PDF attachment worker response exceeded its limit")
            if (child.waitFor() != 0) throw IOException("PDF attachment worker failed")
            response
        }
    }
}
