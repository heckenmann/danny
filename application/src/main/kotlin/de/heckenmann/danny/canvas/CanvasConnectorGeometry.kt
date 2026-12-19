/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasConnectorEditAction
import de.heckenmann.danny.protocol.CanvasConnectorEndpoint
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import de.heckenmann.danny.protocol.CanvasPoint as ProtocolCanvasPoint

/** Applies connector lifecycle requests and keeps their stable-ID bindings aligned with target geometry. */
internal fun InMemoryCanvasService.applyCanvasConnectorEdit(edit: CanvasConnectorEdit): CanvasSnapshot =
    synchronized(lock) {
        if (edit.documentId != documentId) {
            throw CanvasOperationException("Canvas document changed", "Refresh and retry with the current documentId.", retryable = true)
        }
        if (edit.revision != revision) {
            throw CanvasOperationException("Canvas changed", "Refresh and retry with the current revision.", retryable = true)
        }
        val before = figures.toList()
        val validatedColor = edit.color.takeIf(String::isCanvasColor) ?: error("Connector color must be a #RRGGBB or #AARRGGBB value.")
        require(edit.strokeWidth.isFinite() && edit.strokeWidth in 0.25..64.0) { "Connector width must be between 0.25 and 64." }
        require(edit.strokeStyle in SUPPORTED_CONNECTOR_STYLES) { "Connector style must be solid, dashed, or dotted." }
        when (edit.action) {
            CanvasConnectorEditAction.CREATE -> {
                val start = requireNotNull(edit.start) { "Provide the connector start point." }.toApplicationPoint()
                val end = requireNotNull(edit.end) { "Provide the connector end point." }.toApplicationPoint()
                val startBinding = edit.startFigureId ?: findBindingTarget(start)
                val endBinding = edit.endFigureId ?: findBindingTarget(end)
                validateBindings(startBinding, endBinding)
                figures +=
                    arrow(
                        start = start,
                        end = end,
                        color = validatedColor,
                        strokeWidth = edit.strokeWidth,
                        strokeStyle = edit.strokeStyle,
                        bend = edit.bend?.toApplicationPoint(),
                        startBinding = startBinding,
                        endBinding = endBinding,
                    )
            }
            CanvasConnectorEditAction.CONNECT -> {
                val startId = requireNotNull(edit.startFigureId) { "Provide the start figure ID." }
                val endId = requireNotNull(edit.endFigureId) { "Provide the end figure ID." }
                validateBindings(startId, endId)
                val startTarget = requireFigureId(startId)
                val endTarget = requireFigureId(endId)
                val start = CanvasConnectorGeometry.anchor(startTarget, endTarget.center())
                val end = CanvasConnectorGeometry.anchor(endTarget, startTarget.center())
                figures +=
                    arrow(
                        start = start,
                        end = end,
                        color = validatedColor,
                        strokeWidth = edit.strokeWidth,
                        strokeStyle = edit.strokeStyle,
                        bend = edit.bend?.toApplicationPoint() ?: defaultConnectorBend(start, end),
                        startBinding = startId,
                        endBinding = endId,
                    )
            }
            CanvasConnectorEditAction.RECONNECT -> {
                val connector = requireConnector(edit.connectorId)
                val endpoint = requireNotNull(edit.endpoint) { "Choose the start or end endpoint." }
                val targetId = requireNotNull(edit.targetFigureId) { "Provide the target figure ID." }
                validateBinding(targetId)
                figures[connector.index] =
                    when (endpoint) {
                        CanvasConnectorEndpoint.START -> connector.copy(startBinding = targetId)
                        CanvasConnectorEndpoint.END -> connector.copy(endBinding = targetId)
                    }
            }
            CanvasConnectorEditAction.DETACH -> {
                val connector = requireConnector(edit.connectorId)
                figures[connector.index] =
                    when (edit.endpoint) {
                        CanvasConnectorEndpoint.START -> connector.copy(startBinding = null)
                        CanvasConnectorEndpoint.END -> connector.copy(endBinding = null)
                        null -> connector.copy(startBinding = null, endBinding = null)
                    }
            }
        }
        if (figures == before) return@synchronized toSnapshot()
        persistMutation()
    }

private fun InMemoryCanvasService.findBindingTarget(point: CanvasPoint): String? =
    figures
        .asReversed()
        .firstOrNull { figure ->
            figure.type in CONNECTOR_TARGET_TYPES &&
                figure.mindMapRole != "connector" &&
                figure.layoutBounds().expanded(12.0).let { bounds ->
                    point.x in bounds.left..bounds.right && point.y in bounds.top..bounds.bottom
                }
        }?.id

internal fun InMemoryCanvasService.propagateConnectorBindings() {
    val projected = CanvasConnectorGeometry.propagate(figures)
    if (projected != figures) {
        figures.clear()
        figures.addAll(projected)
    }
}

private fun InMemoryCanvasService.arrow(
    start: CanvasPoint,
    end: CanvasPoint,
    color: String,
    strokeWidth: Double,
    strokeStyle: String,
    bend: CanvasPoint?,
    startBinding: String?,
    endBinding: String?,
): CanvasFigureSnapshot {
    val x = min(start.x, end.x)
    val y = min(start.y, end.y)
    return CanvasFigureSnapshot(
        index = figures.size,
        type = "arrow",
        x = x,
        y = y,
        width = max(abs(end.x - start.x), 1.0),
        height = max(abs(end.y - start.y), 1.0),
        color = color,
        strokeWidth = strokeWidth,
        points = listOf(start.copy(x = start.x - x, y = start.y - y), end.copy(x = end.x - x, y = end.y - y)),
        bend = bend,
        id = UUID.randomUUID().toString(),
        startBinding = startBinding,
        endBinding = endBinding,
        strokeStyle = strokeStyle,
    )
}

private fun InMemoryCanvasService.validateBindings(
    startId: String?,
    endId: String?,
) {
    startId?.let(::validateBinding)
    endId?.let(::validateBinding)
}

private fun InMemoryCanvasService.validateBinding(id: String) {
    require(id.isNotBlank()) { "A connector target ID must not be blank." }
    val target = requireFigureId(id)
    require(target.type in CONNECTOR_TARGET_TYPES && target.mindMapRole != "connector") {
        "Connectors can attach only to rectangles, circles, and mind-map node cards."
    }
}

private fun InMemoryCanvasService.requireConnector(id: String?): CanvasFigureSnapshot {
    val figureId = requireNotNull(id) { "Provide the connector ID." }
    val connector = requireFigureId(figureId)
    require(connector.type == "arrow") { "The requested figure is not an arrow connector." }
    return connector
}

private fun CanvasFigureSnapshot.center() = CanvasPoint(x + width / 2.0, y + height / 2.0)

private fun ProtocolCanvasPoint.toApplicationPoint(): CanvasPoint {
    require(x.isFinite() && y.isFinite()) { "Connector points must be finite." }
    return CanvasPoint(x, y)
}

private object CanvasConnectorGeometry {
    fun propagate(figures: List<CanvasFigureSnapshot>): List<CanvasFigureSnapshot> {
        val byId = figures.associateBy(CanvasFigureSnapshot::id)
        return figures
            .map { connector ->
                if (connector.type != "arrow") return@map connector
                val startTarget = connector.startBinding?.let(byId::get)?.takeIf { it.isBindable() }
                val endTarget = connector.endBinding?.let(byId::get)?.takeIf { it.isBindable() }
                val points = connector.points
                if (points.size < 2) return@map connector.copy(startBinding = null, endBinding = null)
                val oldStart = CanvasPoint(connector.x + points.first().x, connector.y + points.first().y)
                val oldEnd = CanvasPoint(connector.x + points.last().x, connector.y + points.last().y)
                val start = startTarget?.let { anchor(it, endTarget?.center() ?: oldEnd) } ?: oldStart
                val end = endTarget?.let { anchor(it, startTarget?.center() ?: oldStart) } ?: oldEnd
                val x = min(start.x, end.x)
                val y = min(start.y, end.y)
                connector.copy(
                    x = x,
                    y = y,
                    width = max(abs(end.x - start.x), 1.0),
                    height = max(abs(end.y - start.y), 1.0),
                    points =
                        listOf(
                            CanvasPoint(start.x - x, start.y - y),
                            CanvasPoint(end.x - x, end.y - y),
                        ),
                    startBinding = startTarget?.id,
                    endBinding = endTarget?.id,
                )
            }.mapIndexed { index, figure -> figure.copy(index = index) }
    }

    fun anchor(
        target: CanvasFigureSnapshot,
        towards: CanvasPoint,
    ): CanvasPoint {
        val center = target.center()
        val angle = Math.toRadians(-target.rotation)
        val dx = towards.x - center.x
        val dy = towards.y - center.y
        val localX = center.x + dx * cos(angle) - dy * sin(angle)
        val localY = center.y + dx * sin(angle) + dy * cos(angle)
        val halfWidth = target.width / 2.0
        val halfHeight = target.height / 2.0
        val local =
            if (target.type == "circle") {
                val radiusX = halfWidth.coerceAtLeast(0.001)
                val radiusY = halfHeight.coerceAtLeast(0.001)
                val vx = localX - center.x
                val vy = localY - center.y
                val denominator = sqrt(vx * vx / (radiusX * radiusX) + vy * vy / (radiusY * radiusY))
                val scale = if (denominator > 0.0) 1.0 / denominator else 1.0
                CanvasPoint(center.x + vx * scale, center.y + vy * scale)
            } else {
                val vx = localX - center.x
                val vy = localY - center.y
                if (vx == 0.0 && vy == 0.0) {
                    CanvasPoint(center.x + halfWidth, center.y)
                } else {
                    val fx = if (halfWidth > 0.0) abs(vx) / halfWidth else Double.MAX_VALUE
                    val fy = if (halfHeight > 0.0) abs(vy) / halfHeight else Double.MAX_VALUE
                    if (fx >= fy) {
                        CanvasPoint(center.x + if (vx > 0.0) halfWidth else -halfWidth, center.y)
                    } else {
                        CanvasPoint(center.x, center.y + if (vy > 0.0) halfHeight else -halfHeight)
                    }
                }
            }
        val worldAngle = Math.toRadians(target.rotation)
        val anchorX = local.x - center.x
        val anchorY = local.y - center.y
        return CanvasPoint(
            center.x + anchorX * cos(worldAngle) - anchorY * sin(worldAngle),
            center.y + anchorX * sin(worldAngle) + anchorY * cos(worldAngle),
        )
    }

    private fun CanvasFigureSnapshot.isBindable(): Boolean = type in CONNECTOR_TARGET_TYPES && mindMapRole != "connector"
}

private fun defaultConnectorBend(
    start: CanvasPoint,
    end: CanvasPoint,
): CanvasPoint {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val length = sqrt(dx * dx + dy * dy)
    if (length < 0.5) return CanvasPoint(0.0, 0.0)
    val magnitude = length * 0.2
    return CanvasPoint(-dy / length * magnitude, dx / length * magnitude)
}

private fun String.isCanvasColor(): Boolean = matches(Regex("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))

private val SUPPORTED_CONNECTOR_STYLES = setOf("solid", "dashed", "dotted")
private val CONNECTOR_TARGET_TYPES = setOf("rectangle", "circle", "triangle")
