/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBuffer
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.lang.foreign.Arena
import java.nio.channels.FileChannel
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import kotlin.system.exitProcess

/** Standalone PDF attachment process. The host must enforce a private snapshot, heap, deadline, and bounded replies. */
internal object PdfAttachmentWorker {
    private const val MAX_SOURCE_BYTES = 32L * 1024 * 1024

    /** Opens the single host-generated snapshot argument; no other paths are read or written. */
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size != 1) exitProcess(2)
        val reply = DataOutputStream(System.out)
        // Do not mix PDFBox's logging with the binary response.
        System.setOut(System.err)
        val outcome =
            try {
                execute(Path.of(args.single()), DataInputStream(System.`in`), reply)
                0
            } catch (_: Exception) {
                1
            }
        if (outcome != 0) exitProcess(outcome)
    }

    private fun execute(
        snapshot: Path,
        input: DataInputStream,
        output: DataOutputStream,
    ) {
        if (input.readInt() != PdfAttachmentFrames.VERSION) throw IOException("Unknown attachment worker version")
        val operation = input.readUnsignedByte()
        val index =
            when (operation) {
                PdfAttachmentFrames.LIST -> null
                PdfAttachmentFrames.READ_SELECTED -> input.readUnsignedByte()
                else -> throw IOException("Unknown attachment worker operation")
            }
        if (input.read() != -1) throw IOException("Trailing PDF attachment request")
        Arena.ofConfined().use { arena ->
            val mapped =
                FileChannel.open(snapshot, READ, NOFOLLOW_LINKS).use { channel ->
                    val size = channel.size()
                    if (size !in 1..MAX_SOURCE_BYTES) throw IOException("The PDF snapshot is not a supported file")
                    channel.map(FileChannel.MapMode.READ_ONLY, 0, size, arena)
                }
            RandomAccessReadBuffer(mapped.asByteBuffer()).use { source ->
                Loader.loadPDF(source).use { document ->
                    val catalog = PdfAttachmentCatalog.open(document)
                    if (index == null) writeMetadata(output, catalog.list()) else writeBody(output, catalog.read(index))
                }
            }
        }
        output.flush()
    }

    private fun writeMetadata(
        output: DataOutputStream,
        entries: List<PdfAttachmentInfo>,
    ) {
        output.writeInt(PdfAttachmentFrames.VERSION)
        output.writeShort(entries.size)
        entries.forEach { entry ->
            output.writeByte(entry.selectionIndex)
            output.writeUTF(entry.displayName)
            output.writeBoolean(entry.canRead)
        }
    }

    private fun writeBody(
        output: DataOutputStream,
        bytes: ByteArray,
    ) {
        output.writeInt(PdfAttachmentFrames.VERSION)
        output.writeInt(bytes.size)
        output.write(bytes)
    }
}
