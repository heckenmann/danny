/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Maximum page count a viewer document can expose. */
const val MAX_PDF_PAGES = 2_048

/** The displayed page dimensions in points, before fit or zoom. */
data class PdfPageSize(
    /** Horizontal extent after applying the PDF's page rotation. */
    val width: Float,
    /** Vertical extent after applying the PDF's page rotation. */
    val height: Float,
)

/** Largest raster tile edge in pixels. */
const val PDF_MAX_TILE_EDGE = 512

/** Largest full page edge at any zoom. */
const val PDF_MAX_ZOOMED_PAGE_EDGE = 32_768

/** A rectangular tile within a zoomed page. Validated before native calls or pixel allocation. */
data class PdfTileRequest(
    /** Zero-based page index, also checked against the actual document by the worker. */
    val pageIndex: Int,
    /** Width of the requested tile in pixels. */
    val width: Int,
    /** Height of the requested tile in pixels. */
    val height: Int,
    /** Horizontal offset from the zoomed page origin in pixels. */
    val left: Int,
    /** Vertical offset from the zoomed page origin in pixels. */
    val top: Int,
    /** Width of the entire zoomed page, not an allocation size. */
    val pageWidth: Int,
    /** Height of the entire zoomed page, not an allocation size. */
    val pageHeight: Int,
) {
    init {
        require(pageIndex in 0 until MAX_PDF_PAGES) { "Invalid PDF page index" }
        require(width in 1..PDF_MAX_TILE_EDGE && height in 1..PDF_MAX_TILE_EDGE) { "Invalid PDF tile size" }
        require(pageWidth in width..PDF_MAX_ZOOMED_PAGE_EDGE && pageHeight in height..PDF_MAX_ZOOMED_PAGE_EDGE) { "Invalid PDF page size" }
        require(left in 0..pageWidth - width && top in 0..pageHeight - height) { "PDF tile is outside the page" }
    }

    /** Exact byte count for tightly packed, top-down BGRx pixels. */
    val byteCount: Int get() = width * height * BYTES_PER_PIXEL

    private companion object {
        const val BYTES_PER_PIXEL = 4
    }
}

/** Opens workspace PDFs by managed ID using the desktop's bounded renderer. */
fun interface PdfViewerPort {
    /** Stages the selected revision and reads page dimensions. Call off the UI thread. */
    fun open(fileId: String): PdfViewerDocument
}

/** A desktop viewer session for one staged revision of a managed PDF. */
interface PdfViewerDocument : AutoCloseable {
    /** Page dimensions in document order without rendering bitmaps. */
    val pages: List<PdfPageSize>

    /** Renders the selected tile as a defensive copy of top-down BGRx pixels. Call off the UI thread. */
    fun render(request: PdfTileRequest): ByteArray

    /** Stops rendering and releases the staged document. */
    override fun close()
}
