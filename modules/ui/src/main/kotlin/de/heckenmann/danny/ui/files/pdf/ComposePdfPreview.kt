/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read-only fit-page surface for one selected workspace PDF. */
@Composable
internal fun ComposePdfPreview(
    viewer: PdfViewerPort,
    fileId: String,
    modifier: Modifier = Modifier,
) {
    var pageIndex by remember(fileId, viewer) { mutableIntStateOf(0) }
    var pageCount by remember(fileId, viewer) { mutableIntStateOf(0) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember(fileId, viewer) { mutableStateOf<PdfPreviewImage?>(null) }
    var failed by remember(fileId, viewer) { mutableStateOf(false) }
    LaunchedEffect(viewer, fileId) {
        try {
            viewer.withPreviewDocument(fileId) { document ->
                check(document.pages.isNotEmpty())
                pageCount = document.pages.size
                snapshotFlow { pageIndex to viewport }.collectLatest { (index, size) ->
                    if (size.width > 0 && size.height > 0) {
                        val image = document.renderFitPage(index, size.width, size.height).toPreviewImage(index)
                        frame = image
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pageCount > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pageIndex-- }, enabled = pageIndex > 0 && !failed) { Text("Previous page") }
                Text("${pageIndex + 1} of $pageCount")
                TextButton(onClick = { pageIndex++ }, enabled = pageIndex < pageCount - 1 && !failed) { Text("Next page") }
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 560.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .onSizeChanged { viewport = it },
            contentAlignment = Alignment.Center,
        ) {
            val current = frame?.takeIf { it.pageIndex == pageIndex }
            when {
                failed -> Text("This PDF could not be previewed.")
                current == null -> CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = "Loading PDF page" })
                else -> PdfPageCanvas(current)
            }
        }
    }
}

/** Draws tiles together at the same scale without building a full-page backing image. */
@Composable
private fun PdfPageCanvas(frame: PdfPreviewImage) {
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "PDF page ${frame.pageIndex + 1}" }) {
        val scale = minOf(size.width / frame.size.width, size.height / frame.size.height)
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

/** Owns the thumbnails for one page, replacing them together when the page changes. */
private data class PdfPreviewImage(
    /** Prevents a completed render for an earlier navigation action from being displayed. */
    val pageIndex: Int,
    /** Page dimensions used to center its tiles in the available viewport. */
    val size: PdfRasterSize,
    /** Compose-backed raster tiles keyed by their exact position. */
    val tiles: Map<PdfTileRequest, ImageBitmap>,
)

private fun PdfPreviewFrame.toPreviewImage(pageIndex: Int): PdfPreviewImage =
    PdfPreviewImage(
        pageIndex,
        size,
        tiles.mapValues { (request, pixels) ->
            // Packing explicitly makes the BGRA channel order independent of the host's endianness.
            val bytes = ByteBuffer.allocate(request.byteCount).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asIntBuffer().put(pixels)
            val info = ImageInfo(request.width, request.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            Image.makeRaster(info, bytes.array(), request.width * 4).toComposeImageBitmap()
        },
    )
