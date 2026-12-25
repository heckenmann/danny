/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import de.heckenmann.danny.protocol.PdfTileRequest
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/** Checks the native renderer's pixel contract at the desktop UI boundary. */
class PdfTilePixelsTest {
    @Test
    fun `top down BGRx becomes opaque ARGB without reversing rows`() {
        val request = PdfTileRequest(0, 1, 2, 0, 0, 1, 2)
        // The unused fourth byte is not necessarily opaque and must never become alpha.
        val pixels = byteArrayOf(0x33, 0x22, 0x11, 0, -1, 0x66, -128, 9)
        assertContentEquals(intArrayOf(0xff112233.toInt(), 0xff8066ff.toInt()), request.toOpaqueArgb(pixels))
    }

    @Test
    fun `rejects truncated or trailing bytes before decoding`() {
        val request = PdfTileRequest(0, 1, 1, 0, 0, 1, 1)
        // Both directions matter: a malformed worker result cannot change a tile's dimensions.
        assertFailsWith<IllegalArgumentException> { request.toOpaqueArgb(ByteArray(3)) }
        assertFailsWith<IllegalArgumentException> { request.toOpaqueArgb(ByteArray(5)) }
    }
}
