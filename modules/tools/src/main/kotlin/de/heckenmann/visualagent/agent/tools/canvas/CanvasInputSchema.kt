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
            "changesSince",
            "validateLayout",
            "clear",
            "undo",
            "redo",
            "exportPng",
            "applyEdit",
            "applyBatch",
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
            "Required for applyEdit. Copy revision, documentId and IDs from get. Provide complete transforms; " +
                "point samples are relative to each figure origin.",
    )
    val edit: CanvasEditInput?,
    @ToolInputField(
        description = "Canvas-space x; required with y for drawText, drawRect and selectAt.",
    )
    val x: Double?,
    @ToolInputField(
        description = "Canvas-space y; required with x for drawText, drawRect and selectAt.",
    )
    val y: Double?,
    @ToolInputField(description = "Required for drawText; text is placed at x,y.")
    val text: String?,
    @ToolInputField(
        description = "drawRect/resizeFigure width (required with height); optional line/stroke width (default 2).",
    )
    val width: Double?,
    @ToolInputField(description = "Required with width for drawRect and resizeFigure.")
    val height: Double?,
    @ToolInputField(
        description = "Required for drawLine; provide x1/y1 and x2/y2 together.",
    )
    val x1: Double?,
    @ToolInputField
    val y1: Double?,
    @ToolInputField
    val x2: Double?,
    @ToolInputField
    val y2: Double?,
    @ToolInputField(
        description = "Canvas-space center x; drawCircle requires centerX, centerY and radius.",
    )
    val centerX: Double?,
    @ToolInputField
    val centerY: Double?,
    @ToolInputField
    val radius: Double?,
    @ToolInputField(
        description = "Required for drawStroke; ordered canvas-space points with numeric x and y.",
    )
    val points: List<CanvasInputPoint>?,
    @ToolInputField(
        description =
            "Optional text/line/stroke color. For setStyle, sets fill, text or line color by type. " +
                "Use #AARRGGBB for alpha.",
    )
    val color: String?,
    @ToolInputField(
        description =
            "Optional rectangle/circle fill (default #ffffff). Use #RRGGBB or #AARRGGBB.",
    )
    val fillColor: String?,
    @ToolInputField(
        description =
            "Optional drawRect outline or setStyle outline color. Use #RRGGBB or #AARRGGBB.",
    )
    val strokeColor: String?,
    @ToolInputField(
        description =
            "Managed workspace ID for insertImage/openDocument or one importSvg source.",
    )
    val id: String?,
    @ToolInputField(
        description = "Managed relative workspace path for insertImage/openDocument or importSvg.",
    )
    val path: String?,
    @ToolInputField(
        description =
            "Inline SVG for importSvg; provide exactly one of svg, managed workspace id or relative path.",
    )
    val svg: String?,
    @ToolInputField(
        description =
            "Figure index from current get for select/moveFigure/resizeFigure; valid only for that snapshot.",
    )
    val index: Int?,
    @ToolInputField(
        description = "Current get indices for select; takes precedence over index.",
    )
    val indices: List<Int>?,
    @ToolInputField(
        description =
            "Required with deltaY for moveFigure/panBy; panBy uses canvas pixels.",
    )
    val deltaX: Double?,
    @ToolInputField(
        description =
            "Required with deltaX for moveFigure/panBy; panBy uses canvas pixels.",
    )
    val deltaY: Double?,
    @ToolInputField(
        description =
            "Optional saveDocument/exportPng name (defaults: canvas.canvas or canvas-capture.png).",
    )
    val name: String?,
    @ToolInputField(description = "Image format for captureImage conversation attachment.", defaultValue = "png")
    val format: String?,
    @ToolInputField(description = "Nested root object for createMindMap: {text, notes?, marker?, style?, children?}.")
    val root: JsonObject?,
    @ToolInputField(
        description = "Mind-map ID returned in the canvas snapshot; optional only when one map exists.",
    )
    val mindMapId: String?,
    @ToolInputField(description = "Stable node ID returned in the current canvas snapshot.")
    val nodeId: String?,
    @ToolInputField(description = "Destination parent node ID required for reparentMindMapNode.")
    val parentId: String?,
    @ToolInputField(description = "Optional sibling node ID to insert before during reparenting.")
    val beforeNodeId: String?,
    @ToolInputField(description = "Optional node notes for createMindMap or updateMindMapNode.")
    val notes: String?,
    @ToolInputField(description = "Optional marker shown before a node title.")
    val marker: String?,
    @ToolInputField(description = "Optional #RRGGBB or #AARRGGBB node fill override for createMindMap/updateMindMapNode.")
    val style: String?,
    @ToolInputField(
        description =
            "Revision from get; required by style/stack/layer edits and optional for inspect. Stale edits fail; call get again.",
    )
    val revision: Long?,
    @ToolInputField(description = "Optional inspect crop in full-capture pixels: {x,y,width,height}; bounded by preview limits.")
    val region: CanvasPreviewRegionInput?,
    @ToolInputField(description = "Document ID from the same get as revision; required for style/stack/layer edits.")
    val documentId: String?,
    @ToolInputField(description = "Cursor; start at 0, resume with nextSequence.")
    val afterSequence: Long?,
    @ToolInputField(description = "Stable IDs from get/getLayers; required for style, stacking and moveLayers.")
    val selectionIds: List<String>?,
    @ToolInputField(
        description =
            "Optional getLayers ID before which to insert the selection; omit/null sends it to the back.",
    )
    val beforeFigureId: String?,
    @ToolInputField(description = "Stable figure ID returned by getLayers for setLayerName.")
    val figureId: String?,
    @ToolInputField(
        description = "Optional name for setLayerName; requires figureId. An empty or omitted name clears it.",
    )
    val displayName: String?,
    @ToolInputField(description = "Set true to remove the selected shapes' outline.")
    val clearStroke: Boolean?,
    @ToolInputField(
        description = "Optional filters and page controls for a selective get; omitted to preserve the legacy full snapshot response.",
    )
    val query: CanvasQueryInput?,
    @ToolInputField(description = "Page size.")
    val limit: Int?,
    @ToolInputField(
        description =
            "For mutations: compact returns the revision, changed/removed IDs, affected bounds and warnings. Omit to preserve the full legacy result.",
        choices = ["compact"],
    )
    val resultMode: String?,
    @ToolInputField(description = "Revisioned atomic batch; see tool_help for details.")
    val batch: JsonObject?,
    val validation: JsonObject?,
)

@ToolInputContract
private class CanvasQueryInput(
    @ToolInputField(
        description =
            "summary omits content and point arrays; selected returns requested fields; full returns complete fields within output bounds.",
        choices = ["summary", "selected", "full"],
    )
    val detail: String?,
    @ToolInputField(description = "Required for selected detail; figure fields to return.")
    val fields: List<String>?,
    @ToolInputField(description = "Stable figure IDs to include.")
    val ids: List<String>?,
    @ToolInputField(description = "Figure types to include.")
    val types: List<String>?,
    @ToolInputField(description = "Include figures whose names or text contain this value.")
    val nameContains: String?,
    @ToolInputField(description = "Include only selected figures.")
    val selectionOnly: Boolean?,
    @ToolInputField(description = "Include figures intersecting these canvas-space bounds.")
    val filterBounds: CanvasPreviewRegionInput?,
    @ToolInputField(description = "Deterministic ordering.", choices = ["drawOrder", "id"])
    val order: String?,
    @ToolInputField(description = "Page size from 1 to 100.")
    val limit: Int?,
    @ToolInputField(description = "Opaque continuation cursor returned by the previous page.")
    val cursor: String?,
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
private class CanvasEditInput(
    @ToolInputField(required = true, description = "Revision returned by get.")
    val revision: Long,
    @ToolInputField(required = true, description = "Current document ID returned by the same get as revision.")
    val documentId: String?,
    @ToolInputField(description = "Stable figure IDs to select after the edit; use IDs returned by the current get.")
    val selectionIds: List<String>?,
    @ToolInputField(description = "Legacy figure indices to select after the edit; prefer selectionIds from the current get.")
    val selection: List<Int>?,
    @ToolInputField
    val transforms: List<CanvasTransformInput>?,
)

@ToolInputContract
private class CanvasTransformInput(
    @ToolInputField(description = "Legacy target index from the current get. Prefer figureId.")
    val index: Int?,
    @ToolInputField(description = "Stable target figure ID returned by the current get; use this or legacy index.")
    val figureId: String?,
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
    @ToolInputField(required = true)
    val width: Double,
    @ToolInputField(required = true)
    val height: Double,
    @ToolInputField(description = "Optional absolute rotation in degrees.")
    val rotation: Double?,
    @ToolInputField(description = "Optional relative line endpoints or freehand samples; each point is relative to the figure origin.")
    val points: List<CanvasInputPoint>?,
    @ToolInputField(description = "Optional line control point offset from the midpoint.")
    val bend: CanvasInputPoint?,
)
