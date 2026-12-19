/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import de.heckenmann.danny.protocol.CANVAS_STROKE_POINT_LIMIT
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasConnectorEditAction
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasPoint
import de.heckenmann.danny.protocol.CanvasSnapshot
import io.ak1.drawbox.domain.model.Element
import io.ak1.drawbox.domain.model.Intent
import io.ak1.drawbox.domain.model.Mode
import io.ak1.drawbox.domain.model.ShapeType
import io.ak1.drawbox.domain.model.State
import io.ak1.drawbox.domain.model.Viewport
import io.ak1.drawbox.domain.model.positions
import io.ak1.drawbox.domain.usecase.UseCase
import io.ak1.drawbox.presentation.reducer.Reducer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class DrawBoxGestures {
    private val reducer = Reducer(UseCase())
    private var original by mutableStateOf<State?>(null)
    val gestureActive: Boolean get() = original != null
    private var releasing = false
    private var deferredProjection: Pair<CanvasSnapshot, List<Element>>? = null
    private var figureIdsByIndex: Map<Int, String> = emptyMap()
    private var documentId: String? = null

    var state by mutableStateOf(State(mode = Mode.SELECT, strokeWidth = 3f))
        private set
    var revision by mutableStateOf<Long?>(null)
        private set
    var viewportSize by mutableStateOf(IntSize.Zero)

    private val viewportCenter: Offset
        get() = Offset(viewportSize.width / 2f, viewportSize.height / 2f)

    fun insertionArea(): CanvasInsertionArea = CanvasInsertionArea(state.viewport, viewportSize, state.elements)

    fun zoomBy(factor: Float) = reduce(Intent.ZoomBy(factor, viewportCenter))

    fun panBy(
        x: Float,
        y: Float,
    ) = reduce(Intent.PanBy(Offset(x, y)))

    fun resetView() = reduce(Intent.ResetCamera)

    fun restoreView(view: de.heckenmann.danny.protocol.CanvasViewState) {
        state = state.copy(viewport = Viewport(offset = Offset(view.offsetX, view.offsetY), scale = view.scale))
    }

    suspend fun fitDrawing(padding: Float): Boolean {
        val projectedRevision = revision
        val viewport = state.viewport
        val size = viewportSize
        val elements = state.elements
        if (gestureActive || size == IntSize.Zero) return false
        if (elements.isEmpty()) return true
        val drawing =
            withContext(Dispatchers.Default) {
                val bounds = elements.map(Element::cameraBounds)
                Rect(
                    left = bounds.minOf { it.left },
                    top = bounds.minOf { it.top },
                    right = bounds.maxOf { it.right },
                    bottom = bounds.maxOf { it.bottom },
                )
            }
        if (revision != projectedRevision || original != null || state.viewport != viewport || viewportSize != size) return false
        val width = (size.width - 2 * padding).coerceAtLeast(1f)
        val height = (size.height - 2 * padding).coerceAtLeast(1f)
        val scale =
            minOf(
                width / drawing.width.coerceAtLeast(1f),
                height / drawing.height.coerceAtLeast(1f),
            ).coerceIn(Viewport.MIN_SCALE, 1f)
        state = state.copy(viewport = Viewport(offset = viewportCenter - drawing.center * scale, scale = scale))
        return true
    }

    fun project(
        snapshot: CanvasSnapshot,
        elements: List<Element>,
    ) {
        if (revision == snapshot.revision && original != null) {
            // An image may finish loading while its placeholder is being dragged.
            deferredProjection = snapshot to elements
            return
        }
        deferredProjection = null
        original = null
        revision = snapshot.revision
        documentId = snapshot.documentId
        figureIdsByIndex = snapshot.figures.associate { it.index to it.id }
        state =
            state.copy(
                elements = elements,
                selectedIds = snapshot.selectedFigureIndices.mapTo(mutableSetOf(), Int::toString),
                marqueeRect = null,
            )
    }

    fun configure(
        mode: Mode,
        background: Color,
        penColor: Color,
    ) {
        if (state.mode != mode) cancel()
        state = state.copy(mode = mode, bgColor = background, strokeColor = penColor)
    }

    fun begin() {
        cancel()
        original = state
        releasing = false
    }

    fun release() {
        releasing = true
    }

    fun cancel() {
        original?.let { state = state.copy(elements = it.elements, selectedIds = it.selectedIds, marqueeRect = null) }
        original = null
        deferredProjection?.let { (snapshot, elements) -> project(snapshot, elements) }
    }

    fun finish(
        applyEdit: (CanvasEdit) -> Unit,
        drawStroke: (List<CanvasPoint>, Float, Long) -> Unit,
        createConnector: (CanvasConnectorEdit) -> Unit = {},
    ) {
        val start = original ?: return
        val current = state
        val observedRevision = checkNotNull(revision)
        cancel()
        val path = current.elements.lastOrNull() as? Element.Path
        if (path != null && current.elements.size > start.elements.size) {
            val points = path.positions.map(Offset::toCanvasPoint).distinctAdjacentStrokePoints()
            if (points.size > 1) drawStroke(points, path.strokeWidth, observedRevision)
            return
        }
        val arrow = current.elements.lastOrNull() as? Element.Shape
        if (arrow?.shapeType == ShapeType.ARROW && current.elements.size > start.elements.size) {
            val endpoints = arrow.points
            if (endpoints.size >= 2 && documentId != null) {
                val bindings = figureIdsByIndex.entries.associate { (index, id) -> index.toString() to id }
                createConnector(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CREATE,
                        revision = observedRevision,
                        documentId = checkNotNull(documentId),
                        startFigureId = arrow.startBinding?.let(bindings::get),
                        endFigureId = arrow.endBinding?.let(bindings::get),
                        start = endpoints.first().toCanvasPoint(),
                        end = endpoints.last().toCanvasPoint(),
                        color = arrow.strokeColor.toArgbHex(),
                        strokeWidth = arrow.strokeWidth.toDouble(),
                        strokeStyle = arrow.strokeStyle.toCanvasStrokeStyle(),
                        bend = arrow.bend.takeUnless { it == Offset.Zero }?.toCanvasPoint(),
                    ),
                )
            }
            return
        }
        submitChanges(start, current, applyEdit)
    }

    fun accept(
        intent: Intent,
        editable: Boolean,
        applyEdit: (CanvasEdit) -> Unit,
    ) {
        when (intent) {
            is Intent.PanBy, is Intent.ZoomBy, is Intent.ZoomTo, Intent.ResetCamera, is Intent.SetTempPan ->
                reduce(intent)
            is Intent.SyncTextMeasuredHeight -> if (original == null) reduce(intent)
            Intent.EndTransform -> if (!releasing) cancel()
            is Intent.SelectAt, is Intent.RequestTextEditAt ->
                if (editable) {
                    val before = state
                    reduce(intent)
                    if (original == null) submitChanges(before, state, applyEdit)
                }
            is Intent.InsertNewPath,
            is Intent.InsertNewShape,
            is Intent.UpdateLatestPath,
            is Intent.UpdateLatestShape,
            is Intent.MoveSelected,
            is Intent.SetElementBounds,
            is Intent.SetElementRotation,
            is Intent.SetElementPoints,
            is Intent.SetLineBend,
            is Intent.FinalizeArrowBindings,
            is Intent.SetMarqueeRect,
            is Intent.CommitMarquee,
            -> if (editable && original != null && mayReduce(intent)) reduce(intent)
            else -> Unit
        }
    }

    private fun mayReduce(intent: Intent): Boolean =
        intent !is Intent.UpdateLatestPath ||
            ((state.elements.lastOrNull() as? Element.Path)?.samples?.size ?: 0) < CANVAS_STROKE_POINT_LIMIT

    private fun reduce(intent: Intent) {
        state = reducer.reduce(state, intent).copy(history = emptyList(), future = emptyList())
    }

    private fun submitChanges(
        before: State,
        after: State,
        applyEdit: (CanvasEdit) -> Unit,
    ) {
        val revision = revision ?: return
        val changes =
            after.elements
                .zip(before.elements)
                .filter { (edited, original) -> edited != original }
                .map { (edited, _) -> edited.toCanvasTransform() }
        if (changes.isNotEmpty() || before.selectedIds != after.selectedIds) {
            applyEdit(
                CanvasEdit(
                    revision = revision,
                    selection = after.selectedIds.mapTo(mutableSetOf(), String::toInt),
                    transforms =
                        changes.map {
                            it.copy(
                                figureId = figureIdsByIndex[it.index],
                                startBinding = it.startBinding?.toIntOrNull()?.let(figureIdsByIndex::get),
                                endBinding = it.endBinding?.toIntOrNull()?.let(figureIdsByIndex::get),
                            )
                        },
                    documentId = documentId,
                    selectionIds = after.selectedIds.mapNotNullTo(mutableSetOf()) { id -> id.toIntOrNull()?.let(figureIdsByIndex::get) },
                ),
            )
        }
    }
}

private fun Color.toArgbHex(): String = "#${toArgb().toUInt().toString(16).padStart(8, '0')}"

private fun io.ak1.drawbox.domain.model.StrokeStyle.toCanvasStrokeStyle(): String =
    when (this) {
        io.ak1.drawbox.domain.model.StrokeStyle.DASHED -> "dashed"
        io.ak1.drawbox.domain.model.StrokeStyle.DOTTED -> "dotted"
        else -> "solid"
    }

internal fun List<CanvasPoint>.distinctAdjacentStrokePoints(): List<CanvasPoint> {
    val normalized = mutableListOf<CanvasPoint>()
    forEach { point ->
        if (normalized.lastOrNull() != point && normalized.size < CANVAS_STROKE_POINT_LIMIT) normalized += point
    }
    return normalized
}
