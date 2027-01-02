/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfTileRequest
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Owns the thumbnails for one page, replacing them together when the page changes. */
internal data class PdfPreviewImage(
    /** Prevents a completed render for an earlier navigation action from being displayed. */
    val pageIndex: Int,
    /** Page dimensions used to center its tiles in the available viewport. */
    val size: PdfRasterSize,
    /** Compose-backed raster tiles keyed by their exact position. */
    val tiles: Map<PdfTileRequest, ImageBitmap>,
    /** Displayed pixels per page unit. */
    val effectiveScale: Double = 1.0,
)

internal fun PdfPreviewFrame.toPreviewImage(pageIndex: Int): PdfPreviewImage =
    PdfPreviewImage(
        pageIndex,
        size,
        effectiveScale = effectiveScale,
        tiles =
            tiles.mapValues { (request, pixels) ->
                // Packing explicitly makes the BGRA channel order independent of the host's endianness.
                val bytes = ByteBuffer.allocate(request.byteCount).order(ByteOrder.LITTLE_ENDIAN)
                bytes.asIntBuffer().put(pixels)
                val info = ImageInfo(request.width, request.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                Image.makeRaster(info, bytes.array(), request.width * 4).toComposeImageBitmap()
            },
    )

/** Places one lazy tile set at its page-relative position without allocating a full page bitmap. */
@Composable
internal fun PdfPageSurface(
    frame: PdfPreviewImage,
    modifier: Modifier = Modifier,
    fitToContainer: Boolean = false,
) {
    if (fitToContainer) {
        PdfPageCanvas(frame, modifier.fillMaxSize(), fitToContainer = true)
        return
    }
    val density = LocalDensity.current
    val width = with(density) { frame.size.width.toDp() }
    val height = with(density) { frame.size.height.toDp() }
    PdfPageCanvas(frame, modifier.requiredSize(width, height), fitToContainer = false)
}

/** Draws tiles at their exact raster scale without building a full-page backing image. */
@Composable
private fun PdfPageCanvas(
    frame: PdfPreviewImage,
    modifier: Modifier,
    fitToContainer: Boolean,
) {
    Canvas(modifier.semantics { contentDescription = "PDF page ${frame.pageIndex + 1}" }) {
        val scale = if (fitToContainer) minOf(size.width / frame.size.width, size.height / frame.size.height) else 1f
        val left = (size.width - frame.size.width * scale) / 2
        val top = (size.height - frame.size.height * scale) / 2
        withTransform({
            translate(left, top)
            scale(scale, scale, Offset.Zero)
        }) {
            frame.tiles.forEach { (request, bitmap) ->
                drawImage(bitmap, topLeft = Offset(request.left.toFloat(), request.top.toFloat()))
            }
        }
    }
}
