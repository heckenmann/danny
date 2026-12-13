package de.heckenmann.visualagent.agent.tools.canvas

import de.heckenmann.visualagent.agent.tools.api.AnnotatedToolInput
import de.heckenmann.visualagent.agent.tools.api.ToolInputContract
import de.heckenmann.visualagent.agent.tools.api.ToolInputField
import kotlinx.serialization.json.JsonObject

internal val canvasInput = AnnotatedToolInput(CanvasInput::class.java)

@ToolInputContract
private class CanvasInput(
    @ToolInputField(
        choices = [
            "get",
            "clear",
            "undo",
            "redo",
            "exportPng",
            "applyEdit",
            "setStyle",
            "getLayers",
            "moveLayers",
            "setLayerName",
            "bringToFront",
            "bringForward",
            "sendBackward",
            "sendToBack",
            "zoomIn",
            "zoomOut",
            "fitDrawing",
            "resetView",
            "showGrid",
            "hideGrid",
            "selectMode",
            "penMode",
            "panMode",
            "panBy",
            "drawText",
            "drawRect",
            "drawLine",
            "drawStroke",
            "drawCircle",
            "importSvg",
            "insertImage",
            "select",
            "selectAt",
            "moveFigure",
            "resizeFigure",
            "deleteSelectedFigures",
            "saveDocument",
            "openDocument",
            "captureImage",
            "inspect",
            "createMindMap",
            "addMindMapChild",
            "addMindMapSibling",
            "updateMindMapNode",
            "removeMindMapNode",
            "reparentMindMapNode",
            "toggleMindMapCollapsed",
            "relayoutMindMap",
            "clearMindMaps",
        ],
        defaultValue = "get",
    )
    val action: String?,
    @ToolInputField(
        description =
            "Required for applyEdit. Object with revision, optional documentId, selection indices or stable selectionIds, " +
                "and transforms targeting index or figureId. Copy revision, documentId and figure IDs from get. Points are relative to the figure origin.",
    )
    val edit: CanvasEditInput?,
    @ToolInputField(description = "Required with y for drawText, drawRect and selectAt.")
    val x: Double?,
    @ToolInputField(description = "Canvas Y coordinate.")
    val y: Double?,
    @ToolInputField(description = "Required for drawText.")
    val text: String?,
    @ToolInputField(
        description = "Required with height for drawRect and resizeFigure; optional stroke width for drawLine or drawStroke.",
    )
    val width: Double?,
    @ToolInputField(description = "Height for drawRect or resizeFigure.")
    val height: Double?,
    @ToolInputField(description = "Start X; drawLine requires x1, y1, x2 and y2.")
    val x1: Double?,
    @ToolInputField
    val y1: Double?,
    @ToolInputField
    val x2: Double?,
    @ToolInputField
    val y2: Double?,
    @ToolInputField(description = "drawCircle requires centerX, centerY and radius.")
    val centerX: Double?,
    @ToolInputField
    val centerY: Double?,
    @ToolInputField
    val radius: Double?,
    @ToolInputField(description = "Required for drawStroke.")
    val points: List<CanvasInputPoint>?,
    @ToolInputField(
        description =
            "Optional color for text, line or stroke. For setStyle, changes the effective fill, text or stroke color by figure type.",
    )
    val color: String?,
    @ToolInputField(description = "Optional fill for rectangle or circle.")
    val fillColor: String?,
    @ToolInputField(description = "Optional rectangle outline. For setStyle, applies to selected shapes.")
    val strokeColor: String?,
    @ToolInputField(description = "Managed file ID for insertImage or openDocument; alternatively use path.")
    val id: String?,
    @ToolInputField(description = "Managed relative path for insertImage or openDocument.")
    val path: String?,
    @ToolInputField(description = "Inline SVG markup for importSvg; use id or path for an existing workspace SVG.")
    val svg: String?,
    @ToolInputField(description = "Figure index for select, moveFigure or resizeFigure.")
    val index: Int?,
    @ToolInputField(description = "Select several indices instead of index.")
    val indices: List<Int>?,
    @ToolInputField(description = "Horizontal movement; moveFigure or panBy requires deltaX and deltaY.")
    val deltaX: Double?,
    @ToolInputField
    val deltaY: Double?,
    @ToolInputField(description = "Optional file name for saveDocument or exportPng.")
    val name: String?,
    @ToolInputField(description = "Snapshot format for captureImage.", defaultValue = "png")
    val format: String?,
    @ToolInputField(description = "Nested root object for createMindMap: {text, notes?, marker?, style?, children?}.")
    val root: JsonObject?,
    @ToolInputField(description = "Mind-map ID returned in the canvas snapshot; optional only when one map exists.")
    val mindMapId: String?,
    @ToolInputField(description = "Stable node ID returned in the canvas snapshot.")
    val nodeId: String?,
    @ToolInputField(description = "Destination parent node ID required for reparentMindMapNode.")
    val parentId: String?,
    @ToolInputField(description = "Optional sibling node ID to insert before during reparenting.")
    val beforeNodeId: String?,
    @ToolInputField(description = "Optional node notes for createMindMap or updateMindMapNode.")
    val notes: String?,
    @ToolInputField(description = "Optional marker shown before a node title.")
    val marker: String?,
    @ToolInputField(description = "Optional #RRGGBB or #AARRGGBB node fill override.")
    val style: String?,
    @ToolInputField(description = "Expected revision returned by get; optional for inspect, required for style, stacking and layer moves.")
    val revision: Long?,
    @ToolInputField(description = "Optional crop in full capture pixels: {x,y,width,height}, subject to capture limits.")
    val region: CanvasPreviewRegionInput?,
    @ToolInputField(description = "Document ID returned by get; required for style, stacking and layer moves.")
    val documentId: String?,
    @ToolInputField(description = "Stable figure IDs returned by get; required for style, stacking and layer moves.")
    val selectionIds: List<String>?,
    @ToolInputField(
        description =
            "Optional stable layer ID from getLayers. moveLayers places the selection immediately in front of this layer; " +
                "omit or pass null to move it to the back.",
    )
    val beforeFigureId: String?,
    @ToolInputField(description = "Stable figure ID returned by getLayers for setLayerName.")
    val figureId: String?,
    @ToolInputField(description = "Optional display name for setLayerName. Pass an empty string to clear it.")
    val displayName: String?,
    @ToolInputField(description = "Set true to remove the selected shapes' outline.")
    val clearStroke: Boolean?,
)

@ToolInputContract
private class CanvasPreviewRegionInput(
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
    @ToolInputField(required = true)
    val width: Double,
    @ToolInputField(required = true)
    val height: Double,
)

@ToolInputContract
private class CanvasInputPoint(
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
)

@ToolInputContract
private class CanvasEditInput(
    @ToolInputField(required = true, description = "Revision returned by get.")
    val revision: Long,
    @ToolInputField(required = true, description = "Current document ID returned by get.")
    val documentId: String?,
    @ToolInputField(description = "Selected stable figure IDs after applying the edit.")
    val selectionIds: List<String>?,
    @ToolInputField(description = "Legacy selected indices after applying the edit.")
    val selection: List<Int>?,
    @ToolInputField
    val transforms: List<CanvasTransformInput>?,
)

@ToolInputContract
private class CanvasTransformInput(
    @ToolInputField(description = "Legacy figure index. Prefer figureId.")
    val index: Int?,
    @ToolInputField(description = "Stable figure ID returned by get.")
    val figureId: String?,
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
    @ToolInputField(required = true)
    val width: Double,
    @ToolInputField(required = true)
    val height: Double,
    @ToolInputField(description = "Rotation in degrees.")
    val rotation: Double?,
    @ToolInputField(description = "Relative line endpoints or freehand samples.")
    val points: List<CanvasInputPoint>?,
    @ToolInputField(description = "Line control point offset from the midpoint.")
    val bend: CanvasInputPoint?,
)
