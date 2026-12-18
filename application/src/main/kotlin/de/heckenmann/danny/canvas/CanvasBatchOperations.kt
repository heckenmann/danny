/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasBatchOperation
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureStyleEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasStackingAction
import kotlin.math.max
import kotlin.math.min

internal fun CanvasSnapshot.applyBatchOperation(
    operation: CanvasBatchOperation,
    localIds: MutableMap<String, String>,
    revision: Long,
    documentId: String,
): CanvasSnapshot =
    when (operation.action) {
        "createText" -> {
            val text = operation.requiredText()
            val x = operation.required("x")
            val y = operation.required("y")
            createBatchFigure(
                operation,
                localIds,
                "text",
                x,
                y,
                max(80.0, text.length * 8.0),
                24.0,
                content = text,
                color = operation.color ?: DEFAULT_TEXT_COLOR,
            )
        }
        "createRect" -> {
            val x = operation.required("x")
            val y = operation.required("y")
            val width = operation.required("width")
            val height = operation.required("height")
            require(width > 0 && height > 0) { "Rectangle width and height must be positive." }
            createBatchFigure(
                operation,
                localIds,
                "rectangle",
                x,
                y,
                width,
                height,
                color = operation.fillColor ?: DEFAULT_FILL_COLOR,
                strokeColor = operation.strokeColor,
            )
        }
        "createCircle" -> {
            val centerX = operation.required("centerX")
            val centerY = operation.required("centerY")
            val radius = operation.required("radius")
            require(radius > 0) { "Circle radius must be positive." }
            createBatchFigure(
                operation,
                localIds,
                "circle",
                centerX - radius,
                centerY - radius,
                radius * 2,
                radius * 2,
                color = operation.fillColor ?: DEFAULT_FILL_COLOR,
                strokeColor = operation.strokeColor,
            )
        }
        "createLine" -> {
            val x1 = operation.required("x1")
            val y1 = operation.required("y1")
            val x2 = operation.required("x2")
            val y2 = operation.required("y2")
            val left = min(x1, x2)
            val top = min(y1, y2)
            createBatchFigure(
                operation,
                localIds,
                "line",
                left,
                top,
                max(1.0, kotlin.math.abs(x2 - x1)),
                max(1.0, kotlin.math.abs(y2 - y1)),
                color = operation.color ?: DEFAULT_STROKE_COLOR,
                strokeWidth = operation.strokeWidth ?: DEFAULT_STROKE_WIDTH,
                points = listOf(CanvasPoint(x1 - left, y1 - top), CanvasPoint(x2 - left, y2 - top)),
            )
        }
        "createStroke" -> {
            val points =
                operation.points
                    .orEmpty()
                    .map { CanvasPoint(it.x, it.y) }
                    .distinctAdjacent()
            require(points.size in 2..InMemoryCanvasService.MAX_STROKE_POINTS) {
                "A stroke requires 2..${InMemoryCanvasService.MAX_STROKE_POINTS} distinct points."
            }
            require(points.all { it.x.toFloat().isFinite() && it.y.toFloat().isFinite() }) { "Stroke points must be finite." }
            val left = points.minOf(CanvasPoint::x)
            val top = points.minOf(CanvasPoint::y)
            val right = points.maxOf(CanvasPoint::x)
            val bottom = points.maxOf(CanvasPoint::y)
            val width = operation.strokeWidth ?: DEFAULT_STROKE_WIDTH
            require(width > 0 && width.toFloat().isFinite()) { "Stroke width must be positive and finite." }
            createBatchFigure(
                operation,
                localIds,
                "stroke",
                left,
                top,
                max(right - left, width),
                max(bottom - top, width),
                color = operation.color ?: DEFAULT_STROKE_COLOR,
                strokeWidth = width,
                points = points.map { CanvasPoint(it.x - left, it.y - top) },
            )
        }
        "move" -> {
            val target = target(operation, localIds)
            val dx = operation.required("deltaX")
            val dy = operation.required("deltaY")
            applyFigureEdit(target, revision, documentId) { figure ->
                figure.transform(x = figure.x + dx, y = figure.y + dy)
            }
        }
        "resize" -> {
            val target = target(operation, localIds)
            val width = operation.required("width")
            val height = operation.required("height")
            require(width > 0 && height > 0) { "Resize width and height must be positive." }
            applyFigureEdit(target, revision, documentId) { figure -> figure.transform(width = width, height = height) }
        }
        "delete" -> {
            val target = target(operation, localIds)
            applyDesktopEdit(
                CanvasEdit(
                    revision = revision,
                    selection = setOf(target.index),
                    documentId = documentId,
                    selectionIds = setOf(target.id),
                    deleteSelection = true,
                ),
            )
        }
        "setStyle" -> {
            val target = target(operation, localIds)
            require(operation.color != null || operation.strokeColor != null || operation.clearStroke) {
                "setStyle requires color, strokeColor, or clearStroke."
            }
            applyDesktopEdit(
                CanvasEdit(
                    revision = revision,
                    selection = setOf(target.index),
                    documentId = documentId,
                    selectionIds = setOf(target.id),
                    styleChanges =
                        listOf(
                            CanvasFigureStyleEdit(
                                target.id,
                                color = operation.color,
                                strokeColor = operation.strokeColor,
                                updateStrokeColor = operation.strokeColor != null || operation.clearStroke,
                            ),
                        ),
                ),
            )
        }
        "stack" -> {
            val target = target(operation, localIds)
            val stacking = CanvasStackingAction.valueOf(requireNotNull(operation.stackingAction) { "stack requires stackingAction." })
            applyDesktopEdit(
                CanvasEdit(
                    revision = revision,
                    selection = setOf(target.index),
                    documentId = documentId,
                    selectionIds = setOf(target.id),
                    stackingAction = stacking,
                ),
            )
        }
        else -> throw IllegalArgumentException("Unsupported action '${operation.action}'.")
    }

private fun CanvasSnapshot.createBatchFigure(
    operation: CanvasBatchOperation,
    localIds: MutableMap<String, String>,
    type: String,
    x: Double = operation.required("x"),
    y: Double = operation.required("y"),
    width: Double = operation.required("width"),
    height: Double = operation.required("height"),
    content: String = "",
    color: String,
    strokeColor: String? = null,
    strokeWidth: Double = 1.0,
    points: List<CanvasPoint> = emptyList(),
): CanvasSnapshot {
    val localId = requireNotNull(operation.localId) { "Create operations require localId." }
    require(localId.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}"))) { "localId must be a short identifier." }
    require(localId !in localIds) { "localId '$localId' is already declared." }
    require(listOf(x, y, width, height, strokeWidth).all { it.toFloat().isFinite() }) { "Figure geometry must be finite." }
    require(width > 0 && height > 0 && strokeWidth > 0) { "Figure size and stroke width must be positive." }
    require(content.length <= MAX_BATCH_TEXT_CHARACTERS) { "Figure text exceeds the size limit." }
    val figure =
        CanvasFigureSnapshot(
            index = figures.size,
            type = type,
            x = x,
            y = y,
            width = width,
            height = height,
            content = content,
            color = color,
            strokeWidth = strokeWidth,
            points = points,
            strokeColor = strokeColor,
        )
    localIds[localId] = figure.id
    val nextFigures = figures + figure
    return copy(
        figureCount = nextFigures.size,
        figures = nextFigures,
        selectedFigureIndices = setOf(figure.index),
    )
}

private fun CanvasSnapshot.applyFigureEdit(
    target: CanvasFigureSnapshot,
    revision: Long,
    documentId: String,
    transform: (CanvasFigureSnapshot) -> CanvasFigureTransform,
): CanvasSnapshot =
    applyDesktopEdit(
        CanvasEdit(
            revision = revision,
            selection = setOf(target.index),
            documentId = documentId,
            selectionIds = setOf(target.id),
            transforms = listOf(transform(target)),
        ),
    )

private fun CanvasFigureSnapshot.transform(
    x: Double = this.x,
    y: Double = this.y,
    width: Double = this.width,
    height: Double = this.height,
) = CanvasFigureTransform(
    index = index,
    x = x,
    y = y,
    width = width,
    height = height,
    points =
        points.map {
            de.heckenmann.danny.protocol
                .CanvasPoint(it.x, it.y)
        },
    rotation = rotation,
    bend =
        bend?.let {
            de.heckenmann.danny.protocol
                .CanvasPoint(it.x, it.y)
        },
    figureId = id,
    startBinding = startBinding,
    endBinding = endBinding,
    strokeStyle = strokeStyle,
)

private fun CanvasSnapshot.target(
    operation: CanvasBatchOperation,
    localIds: Map<String, String>,
): CanvasFigureSnapshot {
    val figureId = operation.figureId
    val localRef = operation.localRef
    require((figureId == null) != (localRef == null)) { "Provide exactly one of figureId or localRef." }
    val targetId = figureId ?: localIds[localRef] ?: error("localRef '$localRef' must refer to an earlier create operation.")
    val target = figures.firstOrNull { it.id == targetId } ?: error("Figure '$targetId' does not exist in this revision.")
    require(target.mindMapId == null || operation.action == "stack") {
        "Batch ${operation.action} does not support mind-map figures; use a mind-map action or applyEdit."
    }
    return target
}

private const val MAX_BATCH_TEXT_CHARACTERS = 8_000
private const val DEFAULT_TEXT_COLOR = "#24292f"
private const val DEFAULT_FILL_COLOR = "#ffffff"
private const val DEFAULT_STROKE_COLOR = "#1f6feb"
private const val DEFAULT_STROKE_WIDTH = 2.0
