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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.coroutines.ContinuationInterceptor

/** Keeps the staged revision open for one preview and releases it even on cancellation. */
internal suspend fun <T> PdfViewerPort.withPreviewDocument(
    fileId: String,
    useDocument: suspend (PdfViewerDocument) -> T,
): T {
    val callerDispatcher = requireNotNull(currentCoroutineContext()[ContinuationInterceptor])
    return withContext(Dispatchers.IO) {
        open(fileId).use { document ->
            ensureActive()
            withContext(callerDispatcher) { useDocument(document) }
        }
    }
}

/** Fit-page raster dimensions and positioned tiles, without a full-page backing bitmap. */
internal data class PdfPreviewFrame(
    /** Pixel size of the centered page. */
    val size: PdfRasterSize,
    /** Opaque pixel data keyed by the tile's exact page-relative bounds. */
    val tiles: Map<PdfTileRequest, IntArray>,
    /** Displayed pixels per page unit. */
    val effectiveScale: Double = 1.0,
)

/** Largest fit-page raster edge, independent of the current window size. */
private const val MAX_PREVIEW_EDGE = 2_048

/** Builds a bounded frame for one page. Call inside the preview's IO scope. */
internal suspend fun PdfViewerDocument.renderPageViewport(
    pageIndex: Int,
    viewportWidth: Int,
    viewportHeight: Int,
    scaleMode: PdfScaleMode,
    manualScale: Double,
    scrollOffset: Int,
    horizontalOffset: Int = 0,
): PdfPreviewFrame {
    require(viewportWidth > 0 && viewportHeight > 0) { "Invalid PDF preview viewport." }
    val viewport =
        if (scaleMode == PdfScaleMode.FIT_PAGE) {
            PdfRasterSize(minOf(viewportWidth, MAX_PREVIEW_EDGE), minOf(viewportHeight, MAX_PREVIEW_EDGE))
        } else {
            PdfRasterSize(viewportWidth, viewportHeight)
        }
    val raster = PdfPageLayout.rasterSize(pages[pageIndex], viewport, scaleMode, manualScale)
    val visible =
        if (scaleMode == PdfScaleMode.FIT_PAGE) {
            PdfVisibleArea(0, 0, raster.width, raster.height)
        } else {
            val x = horizontalOffset.coerceIn(0, (raster.width - viewportWidth).coerceAtLeast(0))
            val y = scrollOffset.coerceIn(0, (raster.height - viewportHeight).coerceAtLeast(0))
            PdfVisibleArea(x, y, x + viewportWidth, y + viewportHeight)
        }
    val context = currentCoroutineContext()
    val tiles =
        PdfPageLayout
            .tiles(pageIndex, raster, visible)
            .associateWith { request ->
                context.ensureActive()
                request.toOpaqueArgb(render(request))
            }
    context.ensureActive()
    val page = pages[pageIndex]
    val scale =
        if (scaleMode ==
            PdfScaleMode.FIT_PAGE
        ) {
            minOf(viewportWidth.toDouble() / page.width, viewportHeight.toDouble() / page.height)
        } else {
            raster.width.toDouble() /
                page.width
        }
    return PdfPreviewFrame(raster, tiles, scale)
}

/** Values that change which part of the staged PDF should be rendered. */
internal data class PdfPreviewRequest(
    /** Zero-based document page. */
    val pageIndex: Int,
    /** Physical-pixel viewer area. */
    val viewportWidth: Int,
    /** Physical-pixel viewer height. */
    val viewportHeight: Int,
    /** Selected fit or manual scale behavior. */
    val scaleMode: PdfScaleMode,
    /** Scale used for manual zoom. */
    val manualScale: Double,
    /** Current vertical scroll offset in physical pixels. */
    val scrollOffset: Int,
    /** Horizontal scroll offset in physical pixels. */
    val horizontalOffset: Int = 0,
)

/** Collects page and viewport changes while owning one staged document for the viewer session. */
internal suspend fun PdfViewerPort.collectPreview(
    fileId: String,
    requests: Flow<PdfPreviewRequest>,
    onPageCount: (Int) -> Unit,
    onFrame: (PdfPreviewImage) -> Unit,
    onFailure: () -> Unit,
) {
    try {
        withPreviewDocument(fileId) { document ->
            check(document.pages.isNotEmpty())
            onPageCount(document.pages.size)
            requests.collectLatest { request ->
                if (request.viewportWidth > 0 && request.viewportHeight > 0) {
                    val rendered =
                        withContext(Dispatchers.IO) {
                            document.renderPageViewport(
                                request.pageIndex,
                                request.viewportWidth,
                                request.viewportHeight,
                                request.scaleMode,
                                request.manualScale,
                                request.scrollOffset,
                                request.horizontalOffset,
                            )
                        }
                    val image = withContext(Dispatchers.Default) { rendered.toPreviewImage(request.pageIndex) }
                    onFrame(image)
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        onFailure()
    }
}
