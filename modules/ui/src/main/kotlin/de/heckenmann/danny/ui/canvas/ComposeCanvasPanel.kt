/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.model.CanvasMindMap
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureStyleEdit
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.MAX_CANVAS_PREVIEW_SOURCE_BYTES
import de.heckenmann.danny.protocol.MAX_CANVAS_SVG_IMPORT_BYTES
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.requestConfirmation
import de.heckenmann.danny.ui.theme.toHexString
import io.ak1.drawbox.domain.model.Mode
import io.ak1.drawbox.domain.model.Viewport
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher

/**
 * Lets the user draw, navigate and manage files for the active canvas document.
 *
 * Use cases: UC-0000028, UC-0000029, UC-0000030, UC-0000031, UC-0000032,
 * UC-0000033, UC-0000066, UC-0000071, UC-0000160.
 */
@Composable
internal fun CanvasPanel(
    canvasOperations: CanvasPort,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    activityPort: ActivityPort,
    session: CanvasPanelSession = rememberCanvasPanelSession(canvasOperations, activityPort),
    openFiles: (() -> Unit)? = null,
    settingsPort: SettingsPort? = null,
) {
    val snapshot = session.snapshot
    val editor = session.editor
    var previousMindMaps by remember { mutableStateOf<List<CanvasMindMap>?>(null) }
    val fitPadding = with(LocalDensity.current) { 24.dp.toPx() }
    val scheme = MaterialTheme.colorScheme
    val penColor = scheme.onSurface.toHexString()
    val shapeFill = scheme.primaryContainer.toHexString()
    val shapeStroke = scheme.primary.toHexString()
    val circleFill = scheme.secondary.toHexString()
    var recentFill by remember(session) { mutableStateOf(shapeFill) }
    var recentOutline by remember(session) { mutableStateOf(shapeStroke) }
    var recentText by remember(session) { mutableStateOf(penColor) }
    var recentStroke by remember(session) { mutableStateOf(penColor) }
    var layersOpen by remember(session) { mutableStateOf(false) }
    var textEditRequest by remember(session) { mutableStateOf<CanvasTextEditRequest?>(null) }
    val onEdit = { edit: CanvasEdit ->
        session.mutate { canvasOperations.applyEdit(edit) }
    }
    LaunchedEffect(session) { session.loadIfNeeded() }
    LaunchedEffect(session) { session.observeView() }
    DisposableEffect(session) {
        onDispose(session::reportHiddenView)
    }
    val size = editor.viewportSize
    var previousSize by remember(editor) { mutableStateOf(size) }
    var fittedViewport by remember(editor) { mutableStateOf<Viewport?>(null) }
    LaunchedEffect(
        editor,
        editor.gestureActive,
        editor.state.viewport,
        snapshot?.viewGeneration,
        snapshot?.viewRequests,
        snapshot?.mindMaps,
        size,
        editor.revision,
        editor.state.elements,
    ) {
        val current = snapshot ?: return@LaunchedEffect
        if (editor.gestureActive || editor.revision != current.revision || size.width == 0 || size.height == 0) return@LaunchedEffect
        val mapsChanged = previousMindMaps != current.mindMaps && current.mindMaps.isNotEmpty()
        val shrunk = size.width < previousSize.width || size.height < previousSize.height
        if (editor.state.viewport != fittedViewport) fittedViewport = null
        if (mapsChanged || shrunk || (size != previousSize && fittedViewport != null)) {
            withFrameNanos { }
            if (!editor.fitDrawing(fitPadding)) return@LaunchedEffect
            fittedViewport = editor.state.viewport.takeIf { editor.state.elements.isNotEmpty() }
        }
        previousMindMaps = current.mindMaps
        previousSize = size
        session.applyViewRequests(current, fitPadding)
    }

    val imagePicker =
        rememberFilePickerLauncher { selected: PlatformFile? ->
            selected?.file?.let { file ->
                session.mode = Mode.SELECT
                session.mutate {
                    val bytes = file.inputStream().use { it.readNBytes(MAX_CANVAS_PREVIEW_SOURCE_BYTES + 1) }
                    require(bytes.size <= MAX_CANVAS_PREVIEW_SOURCE_BYTES) { "Canvas image input exceeds the 16 MiB limit." }
                    val imported = workspaceFileService.importFile("imports", file.name, bytes)
                    canvasOperations.insertImage(imported.relativePath)
                }
            }
        }
    val svgPicker =
        rememberFilePickerLauncher { selected: PlatformFile? ->
            selected?.file?.let { file ->
                session.mode = Mode.SELECT
                session.importSvg {
                    require(file.name.endsWith(".svg", ignoreCase = true)) { "Choose an SVG file." }
                    val bytes = file.inputStream().use { it.readNBytes(MAX_CANVAS_SVG_IMPORT_BYTES + 1) }
                    require(bytes.size <= MAX_CANVAS_SVG_IMPORT_BYTES) { "SVG input exceeds the 1 MiB limit." }
                    workspaceFileService.importFile("imports", file.name, bytes)
                    bytes.decodeToString()
                }
            }
        }
    val documentActions = rememberCanvasDocumentActions(canvasOperations, workspaceFileService, modalRequester, session)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        CanvasToolbar(
            mode = session.mode,
            onModeChange = { session.mode = it },
            editable = session.editable,
            canClear = (snapshot?.figureCount ?: 0) > 0,
            canDelete = snapshot?.selectedFigureIndices?.isNotEmpty() == true,
            canUndo = snapshot?.canUndo == true,
            canRedo = snapshot?.canRedo == true,
            snapshot = snapshot,
            editor = editor,
            gridVisible = session.gridVisible,
            toggleGrid = session::toggleGrid,
            layersOpen = layersOpen,
            toggleLayers = { layersOpen = !layersOpen },
            openSettings = {
                settingsPort?.let { port ->
                    modalRequester.request(
                        ComposeContentModal("Canvas Settings") { dismiss ->
                            CanvasSettingsContent(port, dismiss)
                        },
                    )
                }
            },
            insertRectangle = {
                val area = editor.insertionArea()
                session.mode = Mode.SELECT
                session.mutate {
                    val center = area.centerFor(120f, 80f)
                    canvasOperations.drawRect(center.x - 60.0, center.y - 40.0, 120.0, 80.0, recentFill, recentOutline)
                }
            },
            insertCircle = {
                val area = editor.insertionArea()
                session.mode = Mode.SELECT
                session.mutate {
                    val center = area.centerFor(96f, 96f)
                    canvasOperations.drawCircle(center.x.toDouble(), center.y.toDouble(), 48.0, recentFill.ifBlank { circleFill })
                }
            },
            insertText = {
                modalRequester.requestCanvasInput("Add text", "Text", "", "Add text") { value ->
                    val area = editor.insertionArea()
                    session.mode = Mode.SELECT
                    session.mutate {
                        val width = (value.length * 8f).coerceAtLeast(80f)
                        val center = area.centerFor(width, 24f)
                        canvasOperations.drawText(value, center.x - width / 2.0, center.y - 12.0, recentText)
                    }
                }
            },
            mindMapActions = {
                CanvasMindMapActions(snapshot, session.editable, modalRequester) { command ->
                    session.mutate { canvasOperations.applyMindMapCommand(command) }
                }
            },
            textActions = {
                CanvasTextActions(snapshot, session.editable) { figure ->
                    snapshot?.let { current ->
                        textEditRequest = CanvasTextEditRequest(figure.id, current.revision, current.documentId, figure.content)
                    }
                }
            },
            importImage = { imagePicker.launch() },
            importSvg = { svgPicker.launch() },
            saveDocument = documentActions::saveDocument,
            exportPng = documentActions::exportPng,
            openFiles = openFiles,
            clear = {
                modalRequester.requestConfirmation(
                    ComposeConfirmationModal("Clear canvas?", "Remove all figures from this drawing.", "Clear canvas") {
                        session.mutate(canvasOperations::clear)
                    },
                )
            },
            delete = { snapshot?.deleteSelectionEdit()?.let(onEdit) },
            undo = { session.mutate(canvasOperations::undo) },
            redo = { session.mutate(canvasOperations::redo) },
            changeColor = { ids, color ->
                val selected = snapshot?.figures.orEmpty().filter { it.id in ids }
                if (selected.any { it.type == "rectangle" || it.type == "circle" || it.mindMapRole == "node-card" }) recentFill = color
                if (selected.any { it.type == "text" || it.mindMapRole == "node-label" }) recentText = color
                if (selected.any { it.type == "line" || it.type == "stroke" }) recentStroke = color
                snapshot?.let {
                    onEdit(
                        CanvasEdit(
                            revision = it.revision,
                            documentId = it.documentId,
                            selectionIds = ids.toSet(),
                            styleChanges = ids.map { id -> CanvasFigureStyleEdit(id, color = color) },
                        ),
                    )
                }
            },
            changeOutline = { ids, color ->
                if (color != null) recentOutline = color
                snapshot?.let {
                    onEdit(
                        CanvasEdit(
                            revision = it.revision,
                            documentId = it.documentId,
                            selectionIds = ids.toSet(),
                            styleChanges =
                                ids.map { id ->
                                    CanvasFigureStyleEdit(id, strokeColor = color, updateStrokeColor = true)
                                },
                        ),
                    )
                }
            },
            changeStacking = { action ->
                snapshot?.let {
                    onEdit(
                        CanvasEdit(
                            revision = it.revision,
                            documentId = it.documentId,
                            selectionIds = it.selectedFigureIndices.mapNotNull { index -> it.figures.getOrNull(index)?.id }.toSet(),
                            stackingAction = action,
                        ),
                    )
                }
            },
            selectionOperation = { operation ->
                snapshot?.let { current ->
                    onEdit(
                        CanvasEdit(
                            revision = current.revision,
                            documentId = current.documentId,
                            selectionIds =
                                current.selectedFigureIndices
                                    .mapNotNull { index ->
                                        current.figures.getOrNull(index)?.id
                                    }.toSet(),
                            selectionOperation = operation,
                        ),
                    )
                }
            },
        )
        CanvasLayerHost(
            snapshot = snapshot,
            session = session,
            canvasOperations = canvasOperations,
            workspaceFileService = workspaceFileService,
            layersOpen = layersOpen,
            onCloseLayers = { layersOpen = false },
            recentStroke = recentStroke,
            onEdit = onEdit,
            textEditRequest = textEditRequest,
            onStartTextEdit = { figureId ->
                snapshot?.figures?.firstOrNull { it.id == figureId }?.let { figure ->
                    textEditRequest = CanvasTextEditRequest(figure.id, snapshot.revision, snapshot.documentId, figure.content)
                }
            },
            onFinishTextEdit = { textEditRequest = null },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                CanvasStatus(session.status)
            }
            if (session.changedModelFigureIds.isNotEmpty()) {
                TextButton(onClick = session::locateModelChanges) { androidx.compose.material3.Text("Locate changes") }
            }
        }
    }
}
