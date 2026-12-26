/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlin.math.ceil

/** Zoom behavior shared by paper layout and the render request planner. */
enum class PdfScaleMode {
    /** Fit the full page within both viewport axes. */
    FIT_PAGE,

    /** Fit the width and let the view scroll vertically. */
    FIT_WIDTH,

    /** Render at the requested zoom level. */
    MANUAL,
}

/** A page's exact raster extent at the selected display scale. */
data class PdfRasterSize(
    /** Full page width in pixels, not a bitmap allocation. */
    val width: Int,
    /** Full page height in pixels, not a bitmap allocation. */
    val height: Int,
) {
    init {
        require(width in 1..PDF_MAX_ZOOMED_PAGE_EDGE && height in 1..PDF_MAX_ZOOMED_PAGE_EDGE)
    }
}

/** Half-open viewport in page-local pixels, possibly partly outside the page. */
data class PdfVisibleArea(
    /** Inclusive horizontal start. */
    val left: Int,
    /** Inclusive vertical start. */
    val top: Int,
    /** Exclusive horizontal end. */
    val right: Int,
    /** Exclusive vertical end. */
    val bottom: Int,
)

/** Plans the visible tiles without ever building a full-page raster or tile list. */
object PdfPageLayout {
    /** Returns an aspect-preserving render extent limited by the pixel budget of the renderer. */
    fun rasterSize(
        page: PdfPageSize,
        viewport: PdfRasterSize,
        mode: PdfScaleMode,
        manualScale: Double = 1.0,
    ): PdfRasterSize {
        require(page.width.isFinite() && page.height.isFinite() && page.width > 0 && page.height > 0)
        val widthScale = viewport.width.toDouble() / page.width
        val heightScale = viewport.height.toDouble() / page.height
        val wanted =
            when (mode) {
                PdfScaleMode.FIT_PAGE -> minOf(widthScale, heightScale)
                PdfScaleMode.FIT_WIDTH -> widthScale
                PdfScaleMode.MANUAL -> manualScale
            }
        require(wanted.isFinite() && wanted > 0)
        val safeScale = minOf(wanted, PDF_MAX_ZOOMED_PAGE_EDGE.toDouble() / maxOf(page.width, page.height))
        return PdfRasterSize(pixels(page.width * safeScale), pixels(page.height * safeScale))
    }

    /** Streams grid-aligned requests only for tiles intersecting the visible page area. */
    fun tiles(
        pageIndex: Int,
        raster: PdfRasterSize,
        visible: PdfVisibleArea,
    ): Sequence<PdfTileRequest> =
        sequence {
            val left = visible.left.coerceIn(0, raster.width)
            val top = visible.top.coerceIn(0, raster.height)
            val right = visible.right.coerceIn(0, raster.width)
            val bottom = visible.bottom.coerceIn(0, raster.height)
            if (left >= right || top >= bottom) return@sequence
            for (y in gridStart(top) until bottom step PDF_MAX_TILE_EDGE) {
                for (x in gridStart(left) until right step PDF_MAX_TILE_EDGE) {
                    yield(tile(pageIndex, raster, x, y))
                }
            }
        }

    private fun pixels(value: Double): Int = ceil(value).toInt().coerceIn(1, PDF_MAX_ZOOMED_PAGE_EDGE)

    private fun gridStart(offset: Int): Int = offset / PDF_MAX_TILE_EDGE * PDF_MAX_TILE_EDGE

    private fun tile(
        pageIndex: Int,
        raster: PdfRasterSize,
        x: Int,
        y: Int,
    ): PdfTileRequest =
        PdfTileRequest(
            pageIndex,
            minOf(PDF_MAX_TILE_EDGE, raster.width - x),
            minOf(PDF_MAX_TILE_EDGE, raster.height - y),
            x,
            y,
            raster.width,
            raster.height,
        )
}
