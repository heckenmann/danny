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
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Exercises actual OS process pipes without requiring the native PDF library in unit tests. */
class PdfWorkerTransportTest {
    private val request = PdfTileRequest(0, 4, 3, 0, 0, 8, 8)

    @Test
    fun `reads response only from a successfully exited worker`() {
        withWorker("ok") { worker ->
            val result = PdfWorkerTransport.render(worker, request, 10_000)
            assertContentEquals(ByteArray(request.byteCount) { 37 }, result)
        }
        withWorker("failure") { worker ->
            val error = assertFailsWith<IOException> { PdfWorkerTransport.render(worker, request, 10_000) }
            assertEquals("PDF worker did not exit successfully", error.message)
        }
    }

    @Test
    fun `deadline stops a worker that never closes the reply pipe`() {
        withWorker("hang") { worker ->
            val error = assertFailsWith<IOException> { PdfWorkerTransport.render(worker, request, 800) }
            assertEquals("PDF worker exceeded its deadline", error.message)
            assertTrue(worker.waitFor(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `interrupting the caller terminates the child`() {
        withWorker("hang") { worker ->
            val attempt =
                FutureTask {
                    runCatching { PdfWorkerTransport.render(worker, request, 30_000) }.exceptionOrNull()
                }
            val caller = Thread.ofVirtual().start(attempt)
            // Interruption must work even when it races the start of the pipe exchange.
            caller.interrupt()
            assertIs<InterruptedException>(attempt.get(5, TimeUnit.SECONDS))
            assertTrue(worker.waitFor(5, TimeUnit.SECONDS))
        }
    }

    private fun withWorker(
        mode: String,
        action: (Process) -> Unit,
    ) {
        val worker = startPdfFixture(mode)
        try {
            action(worker)
        } finally {
            if (worker.isAlive) worker.destroyForcibly()
            worker.waitFor(5, TimeUnit.SECONDS)
        }
    }
}

internal fun startPdfFixture(mode: String): Process {
    val java =
        ProcessHandle.current().info().command().orElseGet {
            Path.of(System.getProperty("java.home"), "bin", "java").toString()
        }
    val classpath =
        listOf(PdfWorkerFixture::class.java, PdfRenderFrame::class.java, PdfTileRequest::class.java, kotlin.Unit::class.java)
            .map {
                Path
                    .of(
                        it.protectionDomain.codeSource.location
                            .toURI(),
                    ).toString()
            }.distinct()
            .joinToString(File.pathSeparator)
    return ProcessBuilder(java, "-Xmx64m", "-cp", classpath, PdfWorkerFixture::class.java.name, mode)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
}

/** Child fixture that deliberately retains stdout in the hang case. */
internal object PdfWorkerFixture {
    @JvmStatic
    fun main(args: Array<String>) {
        val input = DataInputStream(System.`in`)
        val response = DataOutputStream(System.out)
        if (args.single() == "metadata") {
            check(input.readInt() == PdfMetadataFrame.VERSION && input.read() == -1)
            PdfMetadataFrame.writeReply(response, listOf(PdfPageSize(120f, 80f)))
            response.flush()
            return
        }
        val request = PdfRenderFrame.readRequest(input)
        PdfRenderFrame.writeReply(response, request, ByteArray(request.byteCount) { 37 })
        response.flush()
        when (args.single()) {
            "hang" -> Thread.sleep(60_000)
            "failure" -> exitProcess(3)
        }
    }
}
