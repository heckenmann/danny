/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfTileRequest
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Fixed-size request and bounded reply for a one-request worker process. */
internal object PdfRenderFrame {
    const val VERSION = 0x44504601

    /** Writes a request; the caller owns the stream and closes it to mark end of frame. */
    fun writeRequest(
        output: DataOutputStream,
        request: PdfTileRequest,
    ) {
        output.writeInt(VERSION)
        output.writeInt(request.pageIndex)
        output.writeInt(request.width)
        output.writeInt(request.height)
        output.writeInt(request.left)
        output.writeInt(request.top)
        output.writeInt(request.pageWidth)
        output.writeInt(request.pageHeight)
    }

    /** Validates the request before it reaches the PDF engine. */
    fun readRequest(input: DataInputStream): PdfTileRequest {
        readVersion(input)
        val request =
            PdfTileRequest(
                pageIndex = input.readInt(),
                width = input.readInt(),
                height = input.readInt(),
                left = input.readInt(),
                top = input.readInt(),
                pageWidth = input.readInt(),
                pageHeight = input.readInt(),
            )
        requireEnd(input)
        return request
    }

    /** Writes a tightly packed tile with no padding or platform-dependent header. */
    fun writeReply(
        output: DataOutputStream,
        request: PdfTileRequest,
        pixels: ByteArray,
    ) {
        require(pixels.size == request.byteCount) { "Invalid PDF tile payload length" }
        output.writeInt(VERSION)
        output.writeInt(request.width)
        output.writeInt(request.height)
        output.writeInt(pixels.size)
        output.write(pixels)
    }

    /** Allocates only the byte count implied by the original, already validated request. */
    fun readReply(
        input: DataInputStream,
        request: PdfTileRequest,
    ): ByteArray {
        readVersion(input)
        val width = input.readInt()
        val height = input.readInt()
        val size = input.readInt()
        if (width != request.width || height != request.height || size != request.byteCount) {
            throw IOException("Unexpected PDF tile reply dimensions or length")
        }
        val pixels = ByteArray(request.byteCount)
        input.readFully(pixels)
        requireEnd(input)
        return pixels
    }

    private fun readVersion(input: DataInputStream) {
        if (input.readInt() != VERSION) throw IOException("Unknown PDF render frame version")
    }

    private fun requireEnd(input: DataInputStream) {
        if (input.read() != -1) throw IOException("Trailing PDF render frame data")
    }
}
