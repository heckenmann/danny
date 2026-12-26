/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.lang.foreign.Arena
import java.nio.file.Path
import kotlin.system.exitProcess

/** One-shot native rendering entry point; no UI initialization or workspace credentials. */
internal object PdfiumWorker {
    /** Standalone JVM entry point, reserved for the trusted desktop worker launcher. */
    @JvmStatic
    fun main(args: Array<String>) {
        exitProcess(run(args))
    }

    private fun run(args: Array<String>): Int {
        if (args.size != 2) return 2
        return try {
            val engine = Path.of(args[0]).toAbsolutePath()
            val source = Path.of(args[1]).toAbsolutePath()
            val stream = BufferedInputStream(System.`in`)
            val input = DataInputStream(stream)
            val output = DataOutputStream(System.out)
            stream.mark(Int.SIZE_BYTES)
            val version = input.readInt()
            stream.reset()
            when (version) {
                PdfMetadataFrame.VERSION -> {
                    input.readInt()
                    if (input.read() != -1) throw IOException("Trailing PDF metadata request")
                    serve(engine, source) { document -> PdfMetadataFrame.writeReply(output, document.dimensions()) }
                }
                PdfRenderFrame.VERSION -> {
                    val tile = PdfRenderFrame.readRequest(input)
                    serve(engine, source) { document -> PdfRenderFrame.writeReply(output, tile, document.render(tile)) }
                }
                else -> return 2
            }
            output.flush()
            0
        } catch (failure: Exception) {
            val location = failure.stackTrace.firstOrNull { it.className.startsWith("de.heckenmann.danny.") }
            System.err.println("PDF worker failed: ${failure.javaClass.simpleName} at $location")
            1
        }
    }

    private fun serve(
        engine: Path,
        source: Path,
        run: (PdfiumDocument) -> Unit,
    ) {
        Arena.ofConfined().use { arena ->
            PdfiumDocument(arena, engine, source).use(run)
        }
    }
}
