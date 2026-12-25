/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.MAX_PDF_PAGES
import de.heckenmann.danny.protocol.PdfPageSize
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Metadata-only request with no file path or other variable input. */
internal object PdfMetadataFrame {
    const val VERSION = 0x44504602
    private const val MAX_PAGE_POINTS = 32_768f

    /** Writes the one-word request; close the pipe to finish the frame. */
    fun writeRequest(output: DataOutputStream) = output.writeInt(VERSION)

    /** Reads one validated dimension pair per page, with a known upper bound. */
    fun readReply(input: DataInputStream): List<PdfPageSize> {
        if (input.readInt() != VERSION) throw IOException("Unknown PDF metadata frame version")
        val count = input.readInt()
        if (count !in 1..MAX_PDF_PAGES) throw IOException("Invalid PDF page count")
        val pages =
            List(count) {
                val width = input.readFloat()
                val height = input.readFloat()
                if (!(validDimension(width) && validDimension(height))) throw IOException("Invalid PDF page dimensions")
                PdfPageSize(width, height)
            }
        if (input.read() != -1) throw IOException("Trailing PDF metadata frame data")
        return pages
    }

    /** Writes dimensions without rendering page images. */
    fun writeReply(
        output: DataOutputStream,
        pages: List<PdfPageSize>,
    ) {
        require(pages.size in 1..MAX_PDF_PAGES)
        output.writeInt(VERSION)
        output.writeInt(pages.size)
        pages.forEach { page ->
            require(validDimension(page.width) && validDimension(page.height))
            output.writeFloat(page.width)
            output.writeFloat(page.height)
        }
    }

    private fun validDimension(points: Float): Boolean = points > 0f && points <= MAX_PAGE_POINTS
}
