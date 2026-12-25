/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import de.heckenmann.danny.protocol.PdfPageLayout
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfScaleMode
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.PdfViewerPort
import de.heckenmann.danny.protocol.PdfVisibleArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Largest raster edge retained by the fit-page preview, independent of window size. */
private const val MAX_PREVIEW_EDGE = 2_048

/** Keeps the staged revision open for one preview and releases it even on cancellation. */
internal suspend fun <T> PdfViewerPort.withPreviewDocument(
    fileId: String,
    useDocument: suspend (PdfViewerDocument) -> T,
): T =
    withContext(Dispatchers.IO) {
        open(fileId).use { document ->
            ensureActive()
            useDocument(document)
        }
    }

/** Fit-page raster dimensions and positioned tiles, without a full-page backing bitmap. */
internal data class PdfPreviewFrame(
    /** Pixel size of the centered page. */
    val size: PdfRasterSize,
    /** Opaque pixel data keyed by the tile's exact page-relative bounds. */
    val tiles: Map<PdfTileRequest, IntArray>,
)

/** Builds a bounded frame for one page. Call inside the preview's IO scope. */
internal suspend fun PdfViewerDocument.renderFitPage(
    pageIndex: Int,
    viewportWidth: Int,
    viewportHeight: Int,
): PdfPreviewFrame {
    require(viewportWidth > 0 && viewportHeight > 0) { "Invalid PDF preview viewport." }
    val viewport = PdfRasterSize(minOf(viewportWidth, MAX_PREVIEW_EDGE), minOf(viewportHeight, MAX_PREVIEW_EDGE))
    val raster = PdfPageLayout.rasterSize(pages[pageIndex], viewport, PdfScaleMode.FIT_PAGE)
    val context = currentCoroutineContext()
    val tiles =
        PdfPageLayout
            .tiles(pageIndex, raster, PdfVisibleArea(0, 0, raster.width, raster.height))
            .associateWith { request ->
                context.ensureActive()
                request.toOpaqueArgb(render(request))
            }
    context.ensureActive()
    return PdfPreviewFrame(raster, tiles)
}
