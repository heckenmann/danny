/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfTileRequest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks that neither end of the worker protocol can claim arbitrary pixel allocations. */
class PdfRenderFrameTest {
    private val request = PdfTileRequest(1, 32, 16, 10, 20, 240, 160)
    private val pixels = ByteArray(request.byteCount) { it.toByte() }

    @Test
    fun `fixed request and tightly packed reply round trip`() {
        val frame = encode { PdfRenderFrame.writeRequest(it, request) }
        assertEquals(32, frame.size)
        assertEquals(request, PdfRenderFrame.readRequest(input(frame)))
        val reply = encode { PdfRenderFrame.writeReply(it, request, pixels) }
        assertEquals(16 + pixels.size, reply.size)
        assertContentEquals(pixels, PdfRenderFrame.readReply(input(reply), request))
    }

    @Test
    fun `invalid page tile and zoom bounds are rejected`() {
        // Negative edges, a non-fitting tile and extreme coordinates must not reach PDFium.
        assertFailsWith<IllegalArgumentException> { request.copy(pageIndex = 2_048) }
        assertFailsWith<IllegalArgumentException> { request.copy(width = 513) }
        assertFailsWith<IllegalArgumentException> { request.copy(height = 0) }
        assertFailsWith<IllegalArgumentException> { request.copy(left = Int.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { request.copy(top = 145) }
        assertFailsWith<IllegalArgumentException> { request.copy(pageWidth = 32_769) }
        assertFailsWith<IllegalArgumentException> { request.copy(pageHeight = -1) }
    }

    @Test
    fun `inexact request frames fail closed`() {
        val frame = encode { PdfRenderFrame.writeRequest(it, request) }
        // Stray bytes and unknown versions are protocol errors, not future extensions.
        assertFailsWith<IOException> { PdfRenderFrame.readRequest(input(frame + 0.toByte())) }
        assertFailsWith<IOException> { PdfRenderFrame.readRequest(input(frame.copyOf(28))) }
        frame[3] = 2
        assertFailsWith<IOException> { PdfRenderFrame.readRequest(input(frame)) }
    }

    @Test
    fun `untrusted reply header is checked before reading pixels`() {
        val header = encode { PdfRenderFrame.writeReply(it, request, pixels) }.copyOf(16)
        // No payload is present, so the exact diagnostic proves validation precedes payload reads.
        for (variant in listOf(4 to 33, 8 to 17, 12 to Int.MAX_VALUE, 12 to -1)) {
            val mutated = header.copyOf()
            ByteBuffer.wrap(mutated).putInt(variant.first, variant.second)
            val error = assertFailsWith<IOException> { PdfRenderFrame.readReply(input(mutated), request) }
            assertEquals("Unexpected PDF tile reply dimensions or length", error.message)
        }
    }

    @Test
    fun `short extra or invalid reply payloads are rejected`() {
        val reply = encode { PdfRenderFrame.writeReply(it, request, pixels) }
        assertFailsWith<IOException> { PdfRenderFrame.readReply(input(reply.copyOf(reply.size - 1)), request) }
        assertFailsWith<IOException> { PdfRenderFrame.readReply(input(reply + 0.toByte()), request) }
        assertFailsWith<IllegalArgumentException> {
            encode { PdfRenderFrame.writeReply(it, request, ByteArray(0)) }
        }
    }

    private fun input(bytes: ByteArray): DataInputStream = DataInputStream(ByteArrayInputStream(bytes))

    private fun encode(write: (DataOutputStream) -> Unit): ByteArray =
        ByteArrayOutputStream().let { bytes ->
            DataOutputStream(bytes).use(write)
            bytes.toByteArray()
        }
}
