/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.MAX_PDF_PAGES
import de.heckenmann.danny.protocol.PdfPageSize
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks the bounded page inventory that the viewer uses to lay out mixed page sizes. */
class PdfMetadataFrameTest {
    @Test
    fun `request selects metadata and preserves ordered dimensions`() {
        assertContentEquals(
            byteArrayOf(0x44, 0x50, 0x46, 2),
            encode(PdfMetadataFrame::writeRequest),
        )
        val pages = payload(2, 120f, 80f, 80.5f, 120.5f)
        assertEquals(listOf(PdfPageSize(120f, 80f), PdfPageSize(80.5f, 120.5f)), read(pages))
    }

    @Test
    fun `bad count cannot lead to allocation or payload reads`() {
        for (count in listOf(0, -1, MAX_PDF_PAGES + 1, Int.MAX_VALUE)) {
            val error = assertFailsWith<IOException> { read(payload(count)) }
            assertEquals("Invalid PDF page count", error.message)
        }
    }

    @Test
    fun `invalid dimensions and inexact frames are rejected`() {
        for (value in listOf(0f, -1f, 32_769f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFailsWith<IOException> { read(payload(1, value, 80f)) }
            assertFailsWith<IOException> { read(payload(1, 120f, value)) }
        }
        assertFailsWith<IOException> { read(payload(1, 120f)) }
        assertFailsWith<IOException> { read(payload(1, 120f, 80f, 1f)) }
        val invalidVersion = payload(1, 120f, 80f).apply { this[3] = 1 }
        assertFailsWith<IOException> { read(invalidVersion) }
    }

    private fun read(bytes: ByteArray): List<PdfPageSize> = DataInputStream(ByteArrayInputStream(bytes)).use(PdfMetadataFrame::readReply)

    private fun payload(
        count: Int,
        vararg dimensions: Float,
    ): ByteArray =
        encode {
            PdfMetadataFrame.writeRequest(it)
            it.writeInt(count)
            dimensions.forEach(it::writeFloat)
        }

    private fun encode(write: (DataOutputStream) -> Unit): ByteArray =
        ByteArrayOutputStream().let { bytes ->
            DataOutputStream(bytes).use(write)
            bytes.toByteArray()
        }
}
