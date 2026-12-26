/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfScaleMode
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerPort
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read-only, lazy page surface for one selected workspace PDF. */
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
    var scaleMode by remember(fileId, viewer) { mutableStateOf(PdfScaleMode.FIT_PAGE) }
    var manualScale by remember(fileId, viewer) { mutableStateOf(1.0) }
    val scroll = rememberScrollState()
    PdfPreviewLoader(
        viewer,
        fileId,
        request = { PdfPreviewRequest(pageIndex, viewport.width, viewport.height, scaleMode, manualScale, scroll.value) },
        onPageCount = { pageCount = it },
        onFrame = { frame = it },
        onFailure = { failed = true },
    )

    PdfPreviewContent(
        pageIndex,
        pageCount,
        scaleMode,
        manualScale,
        frame,
        failed,
        scroll,
        modifier,
        onPageChange = { target ->
            pageIndex = target.coerceIn(0, pageCount - 1)
            scroll.scrollTo(0)
        },
        onScaleModeChange = { mode ->
            scaleMode = mode
            scroll.scrollTo(0)
        },
        onZoomChange = { factor ->
            scaleMode = PdfScaleMode.MANUAL
            manualScale = (manualScale * factor).coerceIn(0.1, 8.0)
        },
        onViewportChanged = { viewport = it },
    )
}

/** Displays viewer controls and the active page inside the workspace document surface. */
@Composable
private fun PdfPreviewContent(
    pageIndex: Int,
    pageCount: Int,
    scaleMode: PdfScaleMode,
    manualScale: Double,
    frame: PdfPreviewImage?,
    failed: Boolean,
    scroll: androidx.compose.foundation.ScrollState,
    modifier: Modifier,
    onPageChange: suspend (Int) -> Unit,
    onScaleModeChange: suspend (PdfScaleMode) -> Unit,
    onZoomChange: (Double) -> Unit,
    onViewportChanged: (IntSize) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pageCount > 0) {
            PdfPreviewToolbar(
                pageIndex = pageIndex,
                pageCount = pageCount,
                scaleMode = scaleMode,
                manualScale = manualScale,
                enabled = !failed,
                onPageChange = onPageChange,
                onScaleModeChange = onScaleModeChange,
                onZoomChange = onZoomChange,
            )
        }
        PdfPreviewPageArea(pageIndex, scaleMode, frame, failed, scroll, onViewportChanged)
    }
}

/** Measures and displays a single lazy page tile set. */
@Composable
private fun PdfPreviewPageArea(
    pageIndex: Int,
    scaleMode: PdfScaleMode,
    frame: PdfPreviewImage?,
    failed: Boolean,
    scroll: androidx.compose.foundation.ScrollState,
    onViewportChanged: (IntSize) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 560.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .onSizeChanged(onViewportChanged),
        contentAlignment = Alignment.Center,
    ) {
        val current = frame?.takeIf { it.pageIndex == pageIndex }
        when {
            failed -> Text("This PDF could not be previewed.")
            current == null -> CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = "Loading PDF page" })
            scaleMode == PdfScaleMode.FIT_PAGE -> PdfPageSurface(current, Modifier.align(Alignment.Center), fitToContainer = true)
            else -> PdfPageSurface(current, Modifier.align(Alignment.TopCenter).verticalScroll(scroll))
        }
    }
}

/** Loads one staged PDF and renders the latest visible viewport request. */
@Composable
private fun PdfPreviewLoader(
    viewer: PdfViewerPort,
    fileId: String,
    request: () -> PdfPreviewRequest,
    onPageCount: (Int) -> Unit,
    onFrame: (PdfPreviewImage) -> Unit,
    onFailure: () -> Unit,
) {
    LaunchedEffect(viewer, fileId) {
        viewer.collectPreview(
            fileId,
            snapshotFlow { request() }.distinctUntilChanged(),
            onPageCount,
            onFrame,
            onFailure,
        )
    }
}

/** Displays compact page and scale controls, including direct page entry. */
@Composable
private fun PdfPreviewToolbar(
    pageIndex: Int,
    pageCount: Int,
    scaleMode: PdfScaleMode,
    manualScale: Double,
    enabled: Boolean,
    onPageChange: suspend (Int) -> Unit,
    onScaleModeChange: suspend (PdfScaleMode) -> Unit,
    onZoomChange: (Double) -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { scope.launch { onPageChange(pageIndex - 1) } }, enabled = enabled && pageIndex > 0) {
                Text("Previous page")
            }
            Text(
                "${pageIndex + 1} of $pageCount",
                modifier =
                    Modifier.semantics {
                        contentDescription =
                            "Page ${pageIndex + 1} of $pageCount"
                    },
            )
            var pageInput by remember(pageIndex, pageCount) { mutableStateOf((pageIndex + 1).toString()) }
            androidx.compose.material3.OutlinedTextField(
                value = pageInput,
                onValueChange = { value -> if (value.all(Char::isDigit) && value.length <= 5) pageInput = value },
                modifier = Modifier.width(72.dp).semantics { contentDescription = "Page number" },
                singleLine = true,
                enabled = enabled,
            )
            TextButton(
                onClick = { pageInput.toIntOrNull()?.let { scope.launch { onPageChange(it - 1) } } },
                enabled = enabled && pageInput.toIntOrNull()?.let { it in 1..pageCount } == true,
            ) { Text("Go") }
            TextButton(onClick = { scope.launch { onPageChange(pageIndex + 1) } }, enabled = enabled && pageIndex < pageCount - 1) {
                Text("Next page")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onZoomChange(1 / 1.25) }, enabled = enabled && scaleMode != PdfScaleMode.FIT_PAGE) { Text("Zoom out") }
            Text(if (scaleMode == PdfScaleMode.MANUAL) "${(manualScale * 100).toInt()}%" else "Fit")
            TextButton(onClick = { onZoomChange(1.25) }, enabled = enabled) { Text("Zoom in") }
            TextButton(onClick = { scope.launch { onScaleModeChange(PdfScaleMode.FIT_PAGE) } }, enabled = enabled) { Text("Fit page") }
            TextButton(onClick = { scope.launch { onScaleModeChange(PdfScaleMode.FIT_WIDTH) } }, enabled = enabled) { Text("Fit width") }
        }
    }
}

/** Places one lazy tile set at its page-relative position without allocating a full page bitmap. */
@Composable
private fun PdfPageSurface(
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

/** Owns the thumbnails for one page, replacing them together when the page changes. */
internal data class PdfPreviewImage(
    /** Prevents a completed render for an earlier navigation action from being displayed. */
    val pageIndex: Int,
    /** Page dimensions used to center its tiles in the available viewport. */
    val size: PdfRasterSize,
    /** Compose-backed raster tiles keyed by their exact position. */
    val tiles: Map<PdfTileRequest, ImageBitmap>,
)

internal fun PdfPreviewFrame.toPreviewImage(pageIndex: Int): PdfPreviewImage =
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
