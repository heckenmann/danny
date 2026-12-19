/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTextEdit
import de.heckenmann.danny.protocol.CanvasPoint
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import io.ak1.drawbox.DrawBox
import io.ak1.drawbox.domain.model.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun CanvasSurface(
    snapshot: CanvasSnapshot,
    workspace: WorkspaceFilePort,
    mode: Mode,
    editable: Boolean,
    onEdit: (CanvasEdit) -> Unit,
    onStroke: (List<CanvasPoint>, Float, Long) -> Unit,
    modifier: Modifier,
    onConnector: (CanvasConnectorEdit) -> Unit = {},
    editor: DrawBoxGestures = remember(workspace) { DrawBoxGestures() },
    gridVisible: Boolean = snapshot.gridVisible,
    textEditRequest: CanvasTextEditRequest? = null,
    onStartTextEdit: (String) -> Unit = {},
    onFinishTextEdit: () -> Unit = {},
) {
    var canvasFocusEnabled by remember(editor) { mutableStateOf(false) }
    val canvasFocusRequester = remember(editor) { FocusRequester() }
    val canEdit = editable && editor.revision == snapshot.revision
    val currentEditable by rememberUpdatedState(canEdit)
    val currentEdit by rememberUpdatedState(onEdit)
    val currentStartTextEdit by rememberUpdatedState(onStartTextEdit)
    val currentStroke by rememberUpdatedState(onStroke)
    val currentConnector by rememberUpdatedState(onConnector)
    val images = rememberCanvasImageTextures(workspace, snapshot.figures)
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(snapshot, images, scheme) {
        val elements =
            withContext(Dispatchers.Default) {
                val figureIndicesById = snapshot.figures.associate { it.id to it.index }
                snapshot.figures.map { figure -> figure.toDrawBox(figure.imagePlacement()?.let(images::get), scheme, figureIndicesById) }
            }
        editor.project(snapshot, elements)
    }
    LaunchedEffect(mode, scheme) { editor.configure(mode, scheme.surface, scheme.onSurface) }
    LaunchedEffect(canvasFocusEnabled) {
        if (canvasFocusEnabled) {
            // DrawBox owns its focus target; request it after its focus modifiers attach.
            withFrameNanos { }
            canvasFocusRequester.requestFocus()
        }
    }

    Box(
        modifier
            .canvasSurfaceFrame()
            .onSizeChanged { editor.viewportSize = it }
            .onKeyEvent { event ->
                val selectedText = snapshot.selectedTextFigure()
                if (canEdit && event.type == KeyEventType.KeyDown && event.key == Key.F2 && selectedText != null) {
                    currentStartTextEdit(selectedText.id)
                    true
                } else {
                    val deleting = event.type == KeyEventType.KeyDown && (event.key == Key.Delete || event.key == Key.Backspace)
                    if (canEdit && deleting && snapshot.selectedFigureIndices.isNotEmpty()) {
                        onEdit(snapshot.deleteSelectionEdit())
                        true
                    } else {
                        false
                    }
                }
            },
    ) {
        if (editor.revision != null) {
            DrawBox(
                state = editor.state,
                onIntent = { editor.accept(it, canEdit, onEdit) },
                showGrid = gridVisible,
                selectionStyle = scheme.canvasSelectionStyle(),
                modifier =
                    Modifier
                        .focusProperties { canFocus = canvasFocusEnabled }
                        .focusRequester(canvasFocusRequester)
                        .matchParentSize()
                        .testTag("DrawBox canvas")
                        .pointerInput(editor) {
                            try {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    if (canvasFocusEnabled) canvasFocusRequester.requestFocus() else canvasFocusEnabled = true
                                    if (currentEditable) editor.begin()
                                    var event = awaitPointerEvent(PointerEventPass.Initial)
                                    while (event.changes.any { it.pressed }) event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.changes.any { it.changedToUp() }) editor.release() else editor.cancel()
                                    awaitPointerEvent(PointerEventPass.Final)
                                    if (currentEditable) editor.finish(currentEdit, currentStroke, currentConnector) else editor.cancel()
                                }
                            } finally {
                                editor.cancel()
                            }
                        },
            )
        }
        if (snapshot.figureCount == 0 && editor.state.elements.isEmpty()) {
            Text(
                text = if (mode == Mode.PEN || mode == Mode.ARROW) "Drag to draw" else "Draw with Pen or use Insert",
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        textEditRequest?.let { request ->
            val figure = snapshot.figures.firstOrNull { it.id == request.figureId }
            if (figure != null) {
                CanvasInlineTextEditor(
                    request = request,
                    figure = figure,
                    snapshot = snapshot,
                    viewport = editor.state.viewport,
                    viewportSize = editor.viewportSize,
                    editable = editable,
                    onEdit = onEdit,
                    onCancel = onFinishTextEdit,
                )
            }
        }
    }
}

@Composable
private fun CanvasInlineTextEditor(
    request: CanvasTextEditRequest,
    figure: de.heckenmann.danny.protocol.CanvasFigureSnapshot,
    snapshot: CanvasSnapshot,
    viewport: io.ak1.drawbox.domain.model.Viewport,
    viewportSize: IntSize,
    editable: Boolean,
    onEdit: (CanvasEdit) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember(request) { mutableStateOf(request.content) }
    val density = LocalDensity.current
    val scale = viewport.scale
    val availableWidth = viewportSize.width.coerceAtLeast(1).toFloat()
    val widthPx = (figure.width.toFloat() * scale).coerceIn(minOf(180f, availableWidth), minOf(480f, availableWidth))
    val x =
        (figure.x.toFloat() * scale + viewport.offset.x)
            .roundToInt()
            .coerceIn(0, (availableWidth - widthPx).roundToInt().coerceAtLeast(0))
    val y = (figure.y.toFloat() * scale + viewport.offset.y).roundToInt()
    val width = with(density) { widthPx.toDp() }
    var editorHeight by remember(request) { mutableStateOf(0) }
    val isCurrent = snapshot.revision == request.revision && snapshot.documentId == request.documentId
    val focusRequester = remember(request) { FocusRequester() }
    val save = {
        if (editable && isCurrent && text.length <= 32_768) {
            onEdit(
                CanvasEdit(
                    revision = request.revision,
                    documentId = request.documentId,
                    selectionIds = setOf(request.figureId),
                    textChanges = listOf(CanvasFigureTextEdit(request.figureId, text)),
                ),
            )
            onCancel()
        }
    }
    LaunchedEffect(request) {
        withFrameNanos { }
        focusRequester.requestFocus()
    }
    Column(
        modifier =
            Modifier
                .offset { IntOffset(x, clampedCanvasEditorY(y, editorHeight, viewportSize.height)) }
                .width(width)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                .padding(8.dp)
                .onSizeChanged { editorHeight = it.height },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { value -> if (value.length <= 32_768) text = value },
            label = { Text("Edit text") },
            minLines = 2,
            maxLines = 8,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("Canvas inline text editor")
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            event.key == Key.Escape -> {
                                onCancel()
                                true
                            }
                            event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed) -> {
                                save()
                                true
                            }
                            else -> false
                        }
                    },
        )
        if (!isCurrent) {
            Text("Canvas changed. Cancel and reopen the editor to avoid overwriting newer text.", color = MaterialTheme.colorScheme.error)
        }
        Row {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
            TextButton(
                onClick = save,
                enabled = editable && isCurrent && text.length <= 32_768,
            ) { Text("Save") }
        }
    }
}

@Composable
internal fun Modifier.canvasSurfaceFrame(): Modifier {
    val shape = RoundedCornerShape(8.dp)
    return clip(shape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        .background(MaterialTheme.colorScheme.surface)
}

internal fun CanvasSnapshot.deleteSelectionEdit(): CanvasEdit =
    CanvasEdit(
        revision = revision,
        selection = selectedFigureIndices,
        deleteSelection = true,
        documentId = documentId,
        selectionIds = selectedFigureIndices.mapNotNullTo(mutableSetOf()) { index -> figures.getOrNull(index)?.id },
    )
