package de.heckenmann.visualagent.agent.tools.canvas

import de.heckenmann.visualagent.agent.tools.AgentTool
import de.heckenmann.visualagent.agent.tools.VisualAgentTool
import de.heckenmann.visualagent.agent.tools.api.CanvasToolPort
import de.heckenmann.visualagent.agent.tools.api.ToolDefinition
import de.heckenmann.visualagent.agent.tools.api.ToolId
import de.heckenmann.visualagent.agent.tools.api.ToolResult
import de.heckenmann.visualagent.agent.tools.failure
import de.heckenmann.visualagent.agent.tools.parseObject
import de.heckenmann.visualagent.agent.tools.string
import de.heckenmann.visualagent.agent.tools.success
import de.heckenmann.visualagent.agent.tools.toFunctionName
import de.heckenmann.visualagent.model.CanvasMindMapAction
import de.heckenmann.visualagent.model.CanvasMindMapCommand
import de.heckenmann.visualagent.model.CanvasMindMapNodeInput
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Tool that lets sub-agents inspect and edit the structured canvas.
 *
 * Use cases: UC-0000032, UC-0000033, UC-0000161.
 */
@AgentTool
class CanvasTool(
    private val canvas: CanvasToolPort,
) : VisualAgentTool {
    override val definition =
        ToolDefinition(
            id = ToolId(CanvasToolConstants.TOOL_ID),
            name = ToolId(CanvasToolConstants.TOOL_ID).toFunctionName(),
            description =
                "Canvas editor. changesSince tracks shared edits; clear/delete/openDocument are destructive.",
            help = CanvasToolHelp.reference,
            input = canvasInput,
        )

    override fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): ToolResult {
        val input = parseObject(inputJson)
        val action = input.string("action") ?: canvasInput.default("action")
        val compactMutation =
            CanvasToolMutationResult.supports(action) && (input.string("resultMode") == "compact" || action == "applyBatch")
        val trackVisibleChange = CanvasToolMutationResult.supports(action) && action != "openDocument"
        return runCatching {
            val resultMode = input.string("resultMode")
            require(resultMode == null || resultMode == "compact") { "resultMode must be compact when provided." }
            require(resultMode != "compact" || CanvasToolMutationResult.supports(action)) {
                "Compact results are supported only for drawing mutations."
            }
            val before =
                when {
                    compactMutation -> canvas.snapshot()
                    trackVisibleChange -> runCatching(canvas::snapshot).getOrNull()
                    else -> null
                }
            val result =
                when (action) {
                    "get" ->
                        if (CanvasToolQuery.isRequested(input)) {
                            CanvasToolQuery.execute(canvas, input)
                        } else {
                            snapshot()
                        }
                    "changesSince" -> canvas.changesSince(input)
                    "validateLayout" ->
                        success(
                            CanvasToolConstants.TOOL_ID,
                            canvas.validateLayout(requireNotNull(input["validation"]) { "Provide validation options." }.toString()),
                        )
                    "undo", "redo" -> success(CanvasToolConstants.TOOL_ID, canvas.history(action == "redo"))
                    "applyEdit" ->
                        success(
                            CanvasToolConstants.TOOL_ID,
                            canvas.applyEdit(requireNotNull(input["edit"]) { "Provide edit." }.toString()),
                        )
                    "applyBatch" ->
                        success(
                            CanvasToolConstants.TOOL_ID,
                            canvas.applyBatch(requireNotNull(input["batch"]) { "Provide batch." }.toString()),
                        )
                    "setStyle" -> canvas.setStyle(input)
                    "getLayers" -> canvas.layers()
                    "moveLayers" -> canvas.moveLayers(input)
                    "setLayerName" -> canvas.setLayerName(input)
                    "bringToFront" -> canvas.stack(input, "BRING_TO_FRONT")
                    "bringForward" -> canvas.stack(input, "BRING_FORWARD")
                    "sendBackward" -> canvas.stack(input, "SEND_BACKWARD")
                    "sendToBack" -> canvas.stack(input, "SEND_TO_BACK")
                    "exportPng" -> success(CanvasToolConstants.TOOL_ID, canvas.exportPng(input.string("name") ?: "canvas-capture.png"))
                    "panBy" ->
                        success(
                            CanvasToolConstants.TOOL_ID,
                            canvas.changeView(action, input.requiredDouble("deltaX"), input.requiredDouble("deltaY")),
                        )
                    "zoomIn",
                    "zoomOut",
                    "fitDrawing",
                    "resetView",
                    "showGrid",
                    "hideGrid",
                    "selectMode",
                    "penMode",
                    "panMode",
                    "connectorMode",
                    -> success(CanvasToolConstants.TOOL_ID, canvas.changeView(action, 0.0, 0.0))
                    "clear" -> success(CanvasToolConstants.TOOL_ID, canvas.clear())
                    "drawText" -> drawText(input)
                    "drawRect" -> drawRect(input)
                    "drawLine" -> drawLine(input)
                    "editConnector" -> canvas.applyConnectorEdit(input)
                    "drawStroke" -> drawStroke(input)
                    "drawCircle" -> drawCircle(input)
                    "importSvg" -> importSvg(input)
                    "insertImage" -> insertImage(input)
                    "select" -> select(input)
                    "selectAt" -> selectAt(input)
                    "moveFigure" -> moveFigure(input)
                    "resizeFigure" -> resizeFigure(input)
                    "deleteSelectedFigures" -> deleteSelectedFigures()
                    "saveDocument" -> saveDocument(input)
                    "openDocument" -> openDocument(input)
                    "captureImage" -> CanvasCapture.captureImage(canvas, input, context)
                    "inspect" -> CanvasInspect.inspect(canvas, input, context)
                    "createMindMap" -> mindMap(input, CanvasMindMapAction.CREATE)
                    "addMindMapChild" -> mindMap(input, CanvasMindMapAction.ADD_CHILD)
                    "addMindMapSibling" -> mindMap(input, CanvasMindMapAction.ADD_SIBLING)
                    "updateMindMapNode" -> mindMap(input, CanvasMindMapAction.UPDATE_NODE)
                    "removeMindMapNode" -> mindMap(input, CanvasMindMapAction.REMOVE_NODE)
                    "reparentMindMapNode" -> mindMap(input, CanvasMindMapAction.REPARENT_NODE)
                    "toggleMindMapCollapsed" -> mindMap(input, CanvasMindMapAction.TOGGLE_COLLAPSED)
                    "relayoutMindMap" -> mindMap(input, CanvasMindMapAction.RELAYOUT)
                    "clearMindMaps" -> mindMap(input, CanvasMindMapAction.CLEAR)
                    else -> failure(CanvasToolConstants.TOOL_ID, "Unsupported canvas action")
                }
            val after =
                if (!result.success || !compactMutation && !trackVisibleChange) {
                    null
                } else if (compactMutation) {
                    canvas.snapshot()
                } else {
                    runCatching(canvas::snapshot).getOrNull()
                }
            val visibleChange =
                if (trackVisibleChange && before != null && after != null) {
                    runCatching { CanvasToolMutationResult.visibleContentChanged(before, after) }.getOrDefault(false)
                } else {
                    false
                }
            val annotatedResult = result.copy(canvasVisibleChange = visibleChange)
            if (compactMutation &&
                after != null
            ) {
                CanvasToolMutationResult.compact(requireNotNull(before), after, annotatedResult)
            } else {
                annotatedResult
            }
        }.getOrElse { error ->
            failure(CanvasToolConstants.TOOL_ID, error.message ?: error::class.simpleName.orEmpty())
        }
    }

    private fun snapshot(): ToolResult = success(CanvasToolConstants.TOOL_ID, canvas.snapshot())

    private fun drawText(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.drawText(
                text = input.requiredString("text"),
                x = input.requiredDouble("x"),
                y = input.requiredDouble("y"),
                color = input.string("color") ?: CanvasToolConstants.DEFAULT_TEXT_COLOR,
            ),
        )

    private fun drawRect(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.drawRect(
                x = input.requiredDouble("x"),
                y = input.requiredDouble("y"),
                width = input.requiredDouble("width"),
                height = input.requiredDouble("height"),
                fillColor = input.string("fillColor") ?: CanvasToolConstants.DEFAULT_FILL_COLOR,
                strokeColor = input.string("strokeColor"),
            ),
        )

    private fun drawLine(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.drawLine(
                x1 = input.requiredDouble("x1"),
                y1 = input.requiredDouble("y1"),
                x2 = input.requiredDouble("x2"),
                y2 = input.requiredDouble("y2"),
                color = input.string("color") ?: CanvasToolConstants.DEFAULT_STROKE_COLOR,
                width = input.double("width") ?: CanvasToolConstants.DEFAULT_STROKE_WIDTH,
            ),
        )

    private fun drawStroke(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.drawStroke(
                points = input.requiredPoints("points"),
                color = input.string("color") ?: CanvasToolConstants.DEFAULT_STROKE_COLOR,
                width = input.double("width") ?: CanvasToolConstants.DEFAULT_STROKE_WIDTH,
            ),
        )

    private fun drawCircle(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.drawCircle(
                centerX = input.requiredDouble("centerX"),
                centerY = input.requiredDouble("centerY"),
                radius = input.requiredDouble("radius"),
                fillColor = input.string("fillColor") ?: CanvasToolConstants.DEFAULT_FILL_COLOR,
            ),
        )

    private fun importSvg(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.importSvg(input.string("svg"), input.string("id"), input.string("path")),
        )

    private fun insertImage(input: JsonObject): ToolResult {
        require(input.string("id") != null || input.string("path") != null) { "Missing image id or path" }
        return success(CanvasToolConstants.TOOL_ID, canvas.insertImage(input.string("id"), input.string("path")))
    }

    private fun select(input: JsonObject): ToolResult {
        val indices =
            input["indices"]
                ?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.content.toIntOrNull() }
                ?.toSet()
                ?: input.int("index")?.let { setOf(it) }
                ?: emptySet()
        return success(CanvasToolConstants.TOOL_ID, canvas.select(indices))
    }

    private fun selectAt(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.selectAt(
                x = input.requiredDouble("x"),
                y = input.requiredDouble("y"),
            ),
        )

    private fun moveFigure(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.moveFigure(
                index = input.requiredInt("index"),
                deltaX = input.requiredDouble("deltaX"),
                deltaY = input.requiredDouble("deltaY"),
            ),
        )

    private fun resizeFigure(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.resizeFigure(
                index = input.requiredInt("index"),
                width = input.requiredDouble("width"),
                height = input.requiredDouble("height"),
            ),
        )

    private fun deleteSelectedFigures(): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.deleteSelectedFigures(),
        )

    private fun saveDocument(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.saveDocument(input.string("name") ?: CanvasToolConstants.DEFAULT_DOCUMENT_NAME),
        )

    private fun openDocument(input: JsonObject): ToolResult =
        success(
            CanvasToolConstants.TOOL_ID,
            canvas.openDocument(
                id = input.string("id"),
                path = input.string("path"),
            ),
        )

    private fun mindMap(
        input: JsonObject,
        action: CanvasMindMapAction,
    ): ToolResult {
        val root = input["root"]?.let { Json.decodeFromJsonElement<CanvasMindMapNodeInput>(it) }
        val command =
            CanvasMindMapCommand(
                action = action,
                root = root,
                mapId = input.string("mindMapId"),
                nodeId = input.string("nodeId"),
                parentId = input.string("parentId"),
                beforeNodeId = input.string("beforeNodeId"),
                text = input.string("text"),
                notes = input.string("notes"),
                marker = input.string("marker"),
                style = input.string("style"),
            )
        return success(CanvasToolConstants.TOOL_ID, canvas.applyMindMapCommand(Json.encodeToString(command)))
    }
}
