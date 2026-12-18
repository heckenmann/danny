/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.ConversationContextPolicy
import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolCanvasImage
import de.heckenmann.danny.agent.tools.api.ToolCanvasPoint
import de.heckenmann.danny.agent.tools.api.ToolCanvasPreview
import de.heckenmann.danny.agent.tools.api.ToolCanvasRegion
import de.heckenmann.danny.canvas.CanvasChangeActorContext
import de.heckenmann.danny.canvas.CanvasLayoutValidationRequest
import de.heckenmann.danny.canvas.CanvasOperations
import de.heckenmann.danny.canvas.CanvasPoint
import de.heckenmann.danny.canvas.CanvasPreviewRegion
import de.heckenmann.danny.canvas.CanvasTextRasterizer
import de.heckenmann.danny.canvas.svg.SvgImportService
import de.heckenmann.danny.knowledge.ConversationStore
import de.heckenmann.danny.model.CanvasMindMapCommand
import de.heckenmann.danny.protocol.CanvasBatchEdit
import de.heckenmann.danny.protocol.CanvasChangeActor
import de.heckenmann.danny.protocol.MAX_CANVAS_SVG_IMPORT_BYTES
import de.heckenmann.danny.workspace.WorkspaceFileService
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.springframework.stereotype.Component
import java.util.Base64
import kotlin.io.path.inputStream

/** Application adapter for canvas operations and snapshot persistence consumed by tools. */
@Component
class CanvasToolPortAdapter(
    private val canvas: CanvasOperations,
    private val conversations: ConversationStore,
    private val workspaceFiles: WorkspaceFileService,
    private val changeActorContext: CanvasChangeActorContext = CanvasChangeActorContext(),
    private val svgImportService: SvgImportService = SvgImportService(),
) : CanvasToolPort {
    override fun snapshot(): String = encode(canvas.snapshot())

    override fun validateLayout(requestJson: String): String =
        encode(canvas.validateLayout(JSON.decodeFromString<CanvasLayoutValidationRequest>(requestJson)))

    override fun measureText(
        text: String,
        width: Double?,
        fontSize: Double,
    ): String = encode(CanvasTextRasterizer.measure(text, width, fontSize))

    override fun history(redo: Boolean): String =
        modelChange(if (redo) "redo" else "undo") {
            encode(if (redo) canvas.redo() else canvas.undo())
        }

    override fun changesSince(
        documentId: String,
        afterSequence: Long,
        limit: Int,
    ): String = encode(canvas.changesSince(documentId, afterSequence, limit))

    override fun applyEdit(json: String): String {
        val edit = Json.decodeFromString<de.heckenmann.danny.protocol.CanvasEdit>(json)
        require(!edit.deleteSelection) { "Use deleteSelectedFigures to delete figures." }
        val operation =
            when {
                edit.styleChanges.isNotEmpty() -> "style"
                edit.nameChanges.isNotEmpty() -> "renameLayer"
                edit.textChanges.isNotEmpty() -> "updateText"
                edit.layerMove != null || edit.stackingAction != null -> "reorderLayers"
                else -> "edit"
            }
        return modelChange(operation) { encode(canvas.applyEdit(edit)) }
    }

    override fun applyBatch(json: String): String =
        modelChange("batch") {
            encode(canvas.applyBatch(Json.decodeFromString<CanvasBatchEdit>(json)))
        }

    override fun exportPng(name: String): String {
        val image = canvas.captureImage("png")
        val filename = if (name.endsWith(".png", true)) name else "$name.png"
        val file = workspaceFiles.createManagedFile("canvas", filename, image.bytes, image.mimeType)
        return buildJsonObject {
            put("id", file.id)
            put("relativePath", file.relativePath)
        }.toString()
    }

    override fun changeView(
        action: String,
        deltaX: Double,
        deltaY: Double,
    ): String = encode(canvas.requestView(action, deltaX, deltaY))

    override fun clear(): String = modelChange("clear") { encode(canvas.clear()) }

    override fun applyMindMapCommand(commandJson: String): String =
        modelChange("mindMapEdit") { encode(canvas.applyMindMapCommand(Json.decodeFromString<CanvasMindMapCommand>(commandJson))) }

    override fun drawText(
        text: String,
        x: Double,
        y: Double,
        color: String,
    ): String = modelChange("drawText") { encode(canvas.drawText(text, x, y, color)) }

    override fun drawRect(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        fillColor: String,
        strokeColor: String?,
    ): String = modelChange("drawRect") { encode(canvas.drawRect(x, y, width, height, fillColor, strokeColor)) }

    override fun drawLine(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        color: String,
        width: Double,
    ): String = modelChange("drawLine") { encode(canvas.drawLine(x1, y1, x2, y2, color, width)) }

    override fun applyConnectorEdit(json: String): String =
        modelChange("connectorEdit") {
            encode(canvas.applyConnectorEdit(Json.decodeFromString<de.heckenmann.danny.protocol.CanvasConnectorEdit>(json)))
        }

    override fun drawStroke(
        points: List<ToolCanvasPoint>,
        color: String,
        width: Double,
    ): String = modelChange("drawStroke") { encode(canvas.drawStroke(points.map { CanvasPoint(it.x, it.y) }, color, width)) }

    override fun drawCircle(
        centerX: Double,
        centerY: Double,
        radius: Double,
        fillColor: String,
    ): String = modelChange("drawCircle") { encode(canvas.drawCircle(centerX, centerY, radius, fillColor)) }

    override fun importSvg(
        svg: String?,
        id: String?,
        path: String?,
    ): String {
        require(listOfNotNull(svg, id, path).size == 1) { "Provide exactly one SVG source: inline svg or a workspace file id/path." }
        val source =
            svg ?: run {
                val record = workspaceFiles.requireFile(id, path)
                require(record.relativePath.endsWith(".svg", ignoreCase = true) || record.mimeType == "image/svg+xml") {
                    "Choose a managed SVG workspace file."
                }
                val bytes =
                    workspaceFiles.resolveManagedPath(record.relativePath).inputStream().use {
                        it.readNBytes(
                            MAX_CANVAS_SVG_IMPORT_BYTES + 1,
                        )
                    }
                require(bytes.size <= MAX_CANVAS_SVG_IMPORT_BYTES) { "SVG input exceeds the 1 MiB limit." }
                bytes.decodeToString()
            }
        val imported = svgImportService.importSvg(source)
        val snapshot = modelChange("importSvg") { canvas.importFigures(imported.figures) }
        return buildJsonObject {
            put("snapshot", JSON.encodeToJsonElement(snapshot))
            put("warnings", JsonArray(imported.warnings.map(::JsonPrimitive)))
        }.toString()
    }

    override fun insertImage(
        id: String?,
        path: String?,
    ): String {
        val record = workspaceFiles.requireFile(id, path)
        workspaceFiles.resolveManagedPath(record.relativePath)
        return modelChange("insertImage") { encode(canvas.insertImage(record.relativePath)) }
    }

    override fun select(indices: Set<Int>): String = encode(canvas.selectFigures(indices))

    override fun selectAt(
        x: Double,
        y: Double,
    ): String = encode(canvas.selectAt(x, y))

    override fun moveFigure(
        index: Int,
        deltaX: Double,
        deltaY: Double,
    ): String = modelChange("moveFigure") { encode(canvas.moveFigure(index, deltaX, deltaY)) }

    override fun resizeFigure(
        index: Int,
        width: Double,
        height: Double,
    ): String = modelChange("resizeFigure") { encode(canvas.resizeFigure(index, width, height)) }

    override fun deleteSelectedFigures(): String = modelChange("delete") { encode(canvas.deleteSelectedFigures()) }

    override fun saveDocument(name: String): String = encode(canvas.saveDocument(name))

    override fun openDocument(
        id: String?,
        path: String?,
    ): String = modelChange("openDocument") { encode(canvas.openDocument(id, path)) }

    override fun captureImage(format: String): ToolCanvasImage =
        canvas.captureImage(format).let { ToolCanvasImage(it.format, it.mimeType, it.bytes, it.width, it.height) }

    override fun inspectPreview(
        expectedRevision: Long?,
        region: ToolCanvasRegion?,
    ): ToolCanvasPreview =
        canvas
            .capturePreview(
                expectedRevision,
                region?.let { CanvasPreviewRegion(it.x, it.y, it.width, it.height) },
            ).let { preview ->
                ToolCanvasPreview(
                    ToolCanvasImage(
                        preview.image.format,
                        preview.image.mimeType,
                        preview.image.bytes,
                        preview.image.width,
                        preview.image.height,
                    ),
                    preview.revision,
                    preview.region?.let { ToolCanvasRegion(it.x, it.y, it.width, it.height) },
                )
            }

    override fun saveCapture(
        sessionId: String,
        image: ToolCanvasImage,
        requestId: String?,
    ): String {
        val metadata =
            buildJsonObject {
                put("type", "image")
                put("source", "canvas")
                put("format", image.format)
                put("mimeType", image.mimeType)
                put("dataUrl", "data:${image.mimeType};base64,${Base64.getEncoder().encodeToString(image.bytes)}")
                put("width", image.width)
                put("height", image.height)
                put("immutable", true)
            }.toString()
        return conversations.saveConversationMessage(
            java.util.UUID
                .randomUUID()
                .toString(),
            sessionId,
            "assistant",
            "Canvas snapshot (${image.format.uppercase()})",
            metadata,
            contextPolicy = ConversationContextPolicy.forRole("assistant"),
            conversationRequestId = requestId,
        )
    }

    private fun <T> modelChange(
        operation: String,
        block: () -> T,
    ): T = changeActorContext.withActor(CanvasChangeActor.MODEL, operation, block)

    private inline fun <reified T> encode(value: T): String = JSON.encodeToString(value)

    private companion object {
        val JSON =
            Json {
                encodeDefaults = true
                prettyPrint = true
            }
    }
}
