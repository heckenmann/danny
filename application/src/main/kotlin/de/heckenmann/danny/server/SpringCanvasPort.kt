/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.canvas.CanvasOperations
import de.heckenmann.danny.canvas.svg.SvgImportService
import de.heckenmann.danny.model.CanvasMindMapCommand
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasDocumentReference
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasImageSnapshot
import de.heckenmann.danny.protocol.CanvasPoint
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.CanvasSvgImportResult
import org.springframework.stereotype.Component
import de.heckenmann.danny.canvas.CanvasDocumentReference as ApplicationCanvasDocumentReference
import de.heckenmann.danny.canvas.CanvasFigureSnapshot as ApplicationCanvasFigureSnapshot
import de.heckenmann.danny.canvas.CanvasImageSnapshot as ApplicationCanvasImageSnapshot
import de.heckenmann.danny.canvas.CanvasPoint as ApplicationCanvasPoint
import de.heckenmann.danny.canvas.CanvasSnapshot as ApplicationCanvasSnapshot

/** Maps the application canvas implementation to the neutral [CanvasPort]. */
@Component
class SpringCanvasPort(
    private val canvasOperations: CanvasOperations,
    private val svgImportService: SvgImportService = SvgImportService(),
) : CanvasPort {
    override fun snapshot(): CanvasSnapshot = protocolBoundary { canvasOperations.snapshot().toProtocol() }

    override fun clear(): CanvasSnapshot = protocolBoundary { canvasOperations.clear().toProtocol() }

    override fun undo(): CanvasSnapshot = protocolBoundary { canvasOperations.undo().toProtocol() }

    override fun redo(): CanvasSnapshot = protocolBoundary { canvasOperations.redo().toProtocol() }

    override fun applyMindMapCommand(command: CanvasMindMapCommand): CanvasSnapshot =
        protocolBoundary { canvasOperations.applyMindMapCommand(command).toProtocol() }

    override fun drawText(
        text: String,
        x: Double,
        y: Double,
        color: String,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.drawText(text, x, y, color).toProtocol() }

    override fun drawRect(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        fillColor: String,
        strokeColor: String?,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.drawRect(x, y, width, height, fillColor, strokeColor).toProtocol() }

    override fun drawLine(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        color: String,
        width: Double,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.drawLine(x1, y1, x2, y2, color, width).toProtocol() }

    override fun applyConnectorEdit(edit: CanvasConnectorEdit): CanvasSnapshot =
        protocolBoundary { canvasOperations.applyConnectorEdit(edit).toProtocol() }

    override fun drawStroke(
        points: List<CanvasPoint>,
        color: String,
        width: Double,
        expectedRevision: Long,
    ): CanvasSnapshot =
        protocolBoundary {
            canvasOperations
                .drawStroke(
                    points.map(CanvasPoint::toApplication),
                    color,
                    width,
                    expectedRevision,
                ).toProtocol()
        }

    override fun drawCircle(
        centerX: Double,
        centerY: Double,
        radius: Double,
        fillColor: String,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.drawCircle(centerX, centerY, radius, fillColor).toProtocol() }

    override fun importSvg(svg: String): CanvasSvgImportResult =
        protocolBoundary {
            val imported = svgImportService.importSvg(svg)
            CanvasSvgImportResult(canvasOperations.importFigures(imported.figures).toProtocol(), imported.warnings)
        }

    override fun insertImage(path: String): CanvasSnapshot = protocolBoundary { canvasOperations.insertImage(path).toProtocol() }

    override fun selectFigures(indices: Set<Int>): CanvasSnapshot =
        protocolBoundary { canvasOperations.selectFigures(indices).toProtocol() }

    override fun selectAt(
        x: Double,
        y: Double,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.selectAt(x, y).toProtocol() }

    override fun moveFigure(
        index: Int,
        deltaX: Double,
        deltaY: Double,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.moveFigure(index, deltaX, deltaY).toProtocol() }

    override fun resizeFigure(
        index: Int,
        width: Double,
        height: Double,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.resizeFigure(index, width, height).toProtocol() }

    override fun deleteSelectedFigures(): CanvasSnapshot = protocolBoundary { canvasOperations.deleteSelectedFigures().toProtocol() }

    override fun reportView(view: de.heckenmann.danny.protocol.CanvasViewState): Boolean =
        protocolBoundary {
            canvasOperations.reportView(view)
        }

    override fun applyEdit(edit: CanvasEdit): CanvasSnapshot = protocolBoundary { canvasOperations.applyEdit(edit).toProtocol() }

    override fun saveDocument(requestedName: String): CanvasDocumentReference =
        protocolBoundary {
            canvasOperations.saveDocument(requestedName).toProtocol()
        }

    override fun openDocument(
        id: String?,
        path: String?,
    ): CanvasSnapshot = protocolBoundary { canvasOperations.openDocument(id, path).toProtocol() }

    override fun captureImage(format: String): CanvasImageSnapshot = protocolBoundary { canvasOperations.captureImage(format).toProtocol() }
}

private fun ApplicationCanvasSnapshot.toProtocol(): CanvasSnapshot =
    CanvasSnapshot(
        figureCount = figureCount,
        zoomPercent = zoomPercent,
        gridVisible = gridVisible,
        selectedFigureIndices = selectedFigureIndices,
        figures = figures.map(ApplicationCanvasFigureSnapshot::toProtocol),
        revision = revision,
        mindMaps = mindMaps,
        canUndo = canUndo,
        canRedo = canRedo,
        viewRequests = viewRequests,
        viewGeneration = viewGeneration,
        appliedView = appliedView,
        documentId = documentId,
        latestChange = latestChange,
    )

private fun ApplicationCanvasFigureSnapshot.toProtocol(): CanvasFigureSnapshot =
    CanvasFigureSnapshot(
        index = index,
        type = type,
        x = x,
        y = y,
        width = width,
        height = height,
        content = content,
        color = color,
        strokeWidth = strokeWidth,
        points = points.map(ApplicationCanvasPoint::toProtocol),
        strokeColor = strokeColor,
        rotation = rotation,
        bend = bend?.toProtocol(),
        mindMapId = mindMapId,
        mindMapNodeId = mindMapNodeId,
        mindMapRole = mindMapRole,
        id = id,
        displayName = displayName,
        startBinding = startBinding,
        endBinding = endBinding,
        strokeStyle = strokeStyle,
        groupId = groupId,
    )

private fun ApplicationCanvasPoint.toProtocol(): CanvasPoint = CanvasPoint(x, y)

private fun CanvasPoint.toApplication(): ApplicationCanvasPoint = ApplicationCanvasPoint(x, y)

private fun ApplicationCanvasDocumentReference.toProtocol(): CanvasDocumentReference =
    CanvasDocumentReference(id, relativePath, mimeType, sha256)

private fun ApplicationCanvasImageSnapshot.toProtocol(): CanvasImageSnapshot = CanvasImageSnapshot(format, mimeType, bytes, width, height)
