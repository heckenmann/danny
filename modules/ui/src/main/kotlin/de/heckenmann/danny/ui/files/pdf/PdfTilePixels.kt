/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import de.heckenmann.danny.protocol.PdfTileRequest

/** Converts one bounded PDFium tile to opaque ARGB, preserving row order. */
internal fun PdfTileRequest.toOpaqueArgb(bgrx: ByteArray): IntArray {
    require(bgrx.size == byteCount) { "Invalid PDF tile byte count." }
    return IntArray(width * height) { pixel ->
        val offset = pixel * 4
        val blue = bgrx[offset].toInt() and 0xff
        val green = bgrx[offset + 1].toInt() and 0xff
        val red = bgrx[offset + 2].toInt() and 0xff
        (0xff shl 24) or (red shl 16) or (green shl 8) or blue
    }
}
