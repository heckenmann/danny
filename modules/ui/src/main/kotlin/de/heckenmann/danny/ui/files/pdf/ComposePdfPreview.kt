/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WidthFull
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.PdfScaleMode
import de.heckenmann.danny.protocol.PdfViewerPort
import de.heckenmann.danny.ui.components.ButtonLabel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Read-only, lazy page surface for one selected workspace PDF. */
@Composable
internal fun ComposePdfPreview(
    viewer: PdfViewerPort,
    fileId: String,
    modifier: Modifier = Modifier,
) {
    var attempt by remember(fileId, viewer) { mutableIntStateOf(0) }
    androidx.compose.runtime.key(fileId, viewer, attempt) {
        PdfPreviewSessionContent(viewer, fileId, modifier) { attempt++ }
    }
}

@Composable
private fun PdfPreviewSessionContent(
    viewer: PdfViewerPort,
    fileId: String,
    modifier: Modifier,
    retry: () -> Unit,
) {
    var pageIndex by remember(fileId, viewer) { mutableIntStateOf(0) }
    var pageCount by remember(fileId, viewer) { mutableIntStateOf(0) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember(fileId, viewer) { mutableStateOf<PdfPreviewImage?>(null) }
    var failed by remember(fileId, viewer) { mutableStateOf(false) }
    var scaleMode by remember(fileId, viewer) { mutableStateOf(PdfScaleMode.FIT_PAGE) }
    var manualScale by remember(fileId, viewer) { mutableStateOf(1.0) }
    val scroll = rememberScrollState()
    val horizontal = rememberScrollState()
    PdfPreviewLoader(
        viewer,
        fileId,
        request = {
            PdfPreviewRequest(pageIndex, viewport.width, viewport.height, scaleMode, manualScale, scroll.value, horizontal.value)
        },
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
        horizontal,
        retry,
        modifier,
        onPageChange = { target ->
            pageIndex = target.coerceIn(0, pageCount - 1)
            scroll.scrollTo(0)
            horizontal.scrollTo(0)
        },
        onScaleModeChange = { mode ->
            if (scaleMode != mode) frame = null
            scaleMode = mode
            scroll.scrollTo(0)
            horizontal.scrollTo(0)
        },
        onZoomChange = { factor ->
            val current = if (scaleMode == PdfScaleMode.MANUAL) manualScale else frame?.effectiveScale ?: return@PdfPreviewContent
            val next = (current * factor).coerceIn(0.1, 8.0)
            if ((next - current) * (factor - 1) > 0) {
                scaleMode = PdfScaleMode.MANUAL
                manualScale = next
            }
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
    horizontal: androidx.compose.foundation.ScrollState,
    retry: () -> Unit,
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
                enabled = !failed && frame?.pageIndex == pageIndex,
                onPageChange = onPageChange,
                onScaleModeChange = onScaleModeChange,
                onZoomChange = onZoomChange,
            )
        }
        PdfPreviewPageArea(pageIndex, scaleMode, frame, failed, scroll, horizontal, retry, onViewportChanged)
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
    horizontal: androidx.compose.foundation.ScrollState,
    retry: () -> Unit,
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
            failed ->
                Column {
                    Text("This PDF could not be previewed.")
                    Text("Check that the file is a readable PDF, then try again.")
                    TextButton(onClick = retry) { ButtonLabel(Icons.Filled.Refresh, "Retry") }
                }
            current == null -> CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = "Loading PDF page" })
            scaleMode == PdfScaleMode.FIT_PAGE -> PdfPageSurface(current, Modifier.align(Alignment.Center), fitToContainer = true)
            else -> PdfPageSurface(current, Modifier.align(Alignment.TopCenter).verticalScroll(scroll).horizontalScroll(horizontal))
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
                ButtonLabel(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous page")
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
            ) { ButtonLabel(Icons.AutoMirrored.Filled.ArrowForward, "Go") }
            TextButton(onClick = { scope.launch { onPageChange(pageIndex + 1) } }, enabled = enabled && pageIndex < pageCount - 1) {
                ButtonLabel(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next page")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onZoomChange(1 / 1.25) }, enabled = enabled) { ButtonLabel(Icons.Filled.ZoomOut, "Zoom out") }
            Text(if (scaleMode == PdfScaleMode.MANUAL) "${(manualScale * 100).toInt()}%" else "Fit")
            TextButton(onClick = { onZoomChange(1.25) }, enabled = enabled) { ButtonLabel(Icons.Filled.ZoomIn, "Zoom in") }
            TextButton(onClick = {
                scope.launch { onScaleModeChange(PdfScaleMode.FIT_PAGE) }
            }, enabled = enabled) { ButtonLabel(Icons.Filled.FitScreen, "Fit page") }
            TextButton(onClick = {
                scope.launch { onScaleModeChange(PdfScaleMode.FIT_WIDTH) }
            }, enabled = enabled) { ButtonLabel(Icons.Filled.WidthFull, "Fit width") }
        }
    }
}
