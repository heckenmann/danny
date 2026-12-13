# UC-0000033: Modify Canvas Via Tool

## Goal

Canvas capture bounds and rendering behavior are specified in UC-0000032 and UC-0000066.
Editing coordinates remain independent of the capture budget; an oversized capture
fails explicitly instead of allocating an unbounded raster or changing the drawing.

Allow enabled sub-agents to inspect and modify the canvas through explicit tool calls.

## Primary Actor

Enabled sub-agent.

## Preconditions

- The canvas tool is enabled for the sub-agent.
- The toolkit-neutral canvas service is available.

## Main Flow

1. The model calls the canvas tool.
2. The tool validates the requested action and inputs.
3. If the native schema is omitted to fit the request context, the model discovers `canvas` with `tool_help` and reads its action reference before calling it.
4. The canvas service applies the requested operation to the current canvas state; `importSvg` converts one complete SVG into a single appended Canvas mutation, and `applyBatch` stages multiple ordered edits and commits them atomically.
5. For document actions, the service reads or writes managed `.canvas` workspace files.
6. The tool returns the updated, inspected, saved, or loaded canvas state.
7. When a successful model mutation changes visible drawing content, the desktop opens the Canvas panel if it is closed and the Canvas auto-open setting is enabled. Read-only calls, failed or no-op mutations, camera changes, and layer-name changes leave a closed panel closed.

The Canvas toolbar's **Canvas actions** menu opens a dedicated **Canvas Settings** dialog.
Its **Open Canvas automatically when the model draws** option defaults to on. Save
persists either choice; Cancel discards the dialog draft. The preference is separate
from workspace auto-reveal, which controls scrolling after the panel opens.

Before export, the model may call `validateLayout` against the current revision.
The read-only report identifies measurable overlap, text overflow, clipping to
an explicitly supplied canvas-space region, low contrast when the solid text
background is known, and spacing below the requested threshold. Results include
stable finding IDs, severity, measurements, affected regions, correction
suggestions, and whether the bounded scan was complete. Unsupported or
transparent backgrounds are reported as unknown rather than assigned a guessed
contrast score. After correcting a finding, the model calls `get` and validates
the new revision again.

For large drawings, the model can request a bounded `get` page by detail level,
stable IDs, selection, type, text/name or canvas-space bounds. It follows the
revision-bound cursor until the requested figures are returned. Summary reads
include a short text/name excerpt and omit freehand samples; selected-field
reads include only the requested figure fields. Mutation calls may opt into
compact results with changed/removed IDs, affected bounds, revision and import
warnings.

For geometric placement, `get` accepts `query.includeGeometry:true` to return
rotated and stroke-aware figure bounds, total document and selection bounds,
and the measured viewport. Bounds use canvas units, origin `(0,0)`, positive x
to the right, positive y down, and the figure center as the rotation pivot.
Viewport state includes the measured surface in pixels, zoom scale and screen
offset, plus whether the view is current, stale, hidden or unavailable. Screen
coordinates follow `screen = world * scale + offset`; inverse conversion is
`world = (screen - offset) / scale`. A
`query.freeSpace:{width,height,margin}` request returns at most nine candidate
rectangles that fit the visible world bounds without overlapping existing
content; it returns no candidates when the view is stale, hidden, unavailable or
no fit exists.
Viewport dimensions are measured in integer surface pixels; converting the
reported world rectangle back to screen space must match its measured corners
within one pixel.

Library evaluation: [DrawBox](https://github.com/akshay2211/DrawBox) already provides the editor's viewport transforms
and element geometry, but it does not expose the model-facing view lifecycle,
surface measurement, or bounded free-space suggestions through this
application's toolkit-neutral protocol. The geometry query therefore derives
its bounded projection from the existing canvas snapshot and reported view;
no additional geometry dependency is needed.

For revision-checked edits, the model uses `revision`, `documentId` and stable figure IDs from the same `get` result. If another actor changes the document, the stale edit fails without redirecting it to a new figure. The model calls `get`, reconciles the intended change against the latest state, and submits a new edit.

## Result

Agents can create, select, move, resize, delete, save, open, import, or capture visual content while the main agent remains limited to orchestration.

## Tool Calls

- `canvas` actions: `get` (default), `inspect`, `clear`, `drawText`, `drawRect`, `drawLine`, `drawStroke`, `drawCircle`, `importSvg`, `insertImage`, `select`, `selectAt`, `moveFigure`, `resizeFigure`, `deleteSelectedFigures`, `applyBatch`, `setStyle`, `getLayers`, `moveLayers`, `bringToFront`, `bringForward`, `sendBackward`, `sendToBack`, `undo`, `redo`, `saveDocument`, `openDocument`, `captureImage`.
- `applyBatch` applies 1–50 ordered create, move, resize, delete, style, or stacking operations from one observed revision/document ID. A create declares a unique `localId` that later operations may reference with `localRef`; any invalid operation or persistence failure leaves the document unchanged. A successful batch advances the revision and undo history once and returns the resolved local IDs.
- `inspect` is read-only. For a confirmed vision-capable selected model, it sends a bounded PNG (optionally cropped in full-capture pixel coordinates) only in the next provider continuation. It reports the render scale and warnings (currently none). For text-only or unknown capability, it returns a bounded geometry summary. Its image is not persisted in chat history, tool results, logs, or the workspace. An optional expected revision rejects stale requests.
- `saveDocument` writes editable `.canvas` JSON under `workspace/canvas/`; `exportPng` writes a managed PNG file; `captureImage` saves an immutable image attachment to conversation history. These actions have different destinations and side effects.
- Mind-map actions: `createMindMap` accepts a nested `root`; `addMindMapChild`, `addMindMapSibling`, `updateMindMapNode`, `removeMindMapNode`, `reparentMindMapNode`, `toggleMindMapCollapsed`, `relayoutMindMap`, and `clearMindMaps` use stable IDs from the returned hierarchy.
- The shared generator derives coordinate and field types from the annotated Canvas input contract; Tool Help and the built-in manual provide examples.

## Code Entry Points

- `de.heckenmann.visualagent.agent.tools.canvas.CanvasTool`
- `de.heckenmann.visualagent.canvas.InMemoryCanvasService`
- `de.heckenmann.visualagent.canvas.CanvasOperations`

## Acceptance Criteria

- The main agent does not receive direct canvas tools.
- Workspace image insertion rejects paths outside the managed workspace.
- Figure selection, movement, resizing, and deletion return updated canvas snapshots.
- `getLayers` returns stable figure IDs in front-to-back order, optional display names, and style capabilities. `setLayerName` sets or clears presentation metadata by stable figure ID and observed revision/document ID; duplicate display names are allowed. `setStyle` uses the observed revision and document ID to update fill, text, line or freehand color and optional shape outline for stable selected IDs; unsupported figures are reported in `skippedIds`.
- `moveLayers` uses the revision and document ID returned by `get`, plus stable `selectionIds`, and places the selection immediately in front of `beforeFigureId` in the front-to-back layer list. Omit `beforeFigureId` to send the selection to the back. Moves are atomic, preserve selected relative order and keep mind-map figures grouped; stale revisions fail without changing the document.
- Stacking actions move one or more stable selected IDs atomically, preserve their relative order and keep mind-map figures grouped; undo/redo and named-document reopen preserve style and order.
- `drawRect` preserves its fill color and optional stroke color separately in the returned snapshot and saved canvas document.
- `drawCircle` preserves its requested fill color in the returned snapshot and saved canvas document.
- `drawLine` preserves both supplied endpoints for diagonal, reversed, horizontal, and vertical segments through snapshots, endpoint edits, default-canvas restart, named-document save/open, and PNG capture.
- Desktop canvas edits are revision-checked and persisted as one ordered mutation after each completed gesture.
- Invalid programmatic freehand strokes return a typed Canvas validation error, which remains a Canvas error across desktop gRPC mapping.
- Save and open actions use managed workspace canvas files.
- Tool responses summarize canvas state or mutation results.
- Legacy `get` and mutation response shapes remain the default. Selective reads use the nested `query` input and are bounded by 100 figures and 28,000 result characters; cursors are bound to the document revision and query filters. A stale cursor requires a fresh query. Long text and point arrays are clipped in bounded detailed pages and report truncation.
- `resultMode:"compact"` returns the new revision/document ID, changed and removed stable figure IDs, affected bounds and any fidelity warnings without returning unrelated figures or stroke samples.
- One `createMindMap` call creates and persists a complete nested hierarchy; other mind-map actions preserve stable node IDs and reject invalid parent changes without modifying the document.
- `importSvg` accepts exactly one inline SVG, managed workspace file ID, or managed workspace path and returns the resulting snapshot with fidelity warnings.
- SVG import supports `rect`, `circle`, `ellipse`, `line`, `path`, `polyline`, `polygon` and `text`, with nested groups and translate/scale/rotate/matrix transforms. Paths become editable strokes, filled paths lose their fill, text uses a Canvas font fallback, group IDs are not retained, rotated or skewed primitive bounds become axis-aligned, and stroke caps/joins are replaced. Unsupported color values fall back without a warning. Definitions, clips, masks, filters, gradients, patterns, markers and styles are skipped. External entities, scripts, event handlers, external references, oversized input and excessive geometry are rejected without fetching resources.
- Camera, grid and mode actions only queue requests for observing desktop sessions. A successful response confirms queuing, not application; use `get` to check pending `viewRequests` and the applied view state.
- Successful model mutations open the Canvas panel only when they change visible figure content and the Canvas auto-open preference is enabled. Layer-name metadata, camera-only changes, export/inspection, failed calls, and no-ops do not open it. This preference does not alter workspace auto-reveal behavior.
- `get` with `query.includeGeometry:true` reports figure bounds including rotations, strokes, bent paths and text layout bounds, selection/document bounds, and measured viewport geometry. `query.freeSpace` returns bounded placement candidates constrained to the current viewport. Missing, stale, and hidden views are identified explicitly; geometry reads do not mutate history.
- `validateLayout` is read-only and revision-bound. It checks text overflow using the same Skia paragraph layout as PNG export, meaningful accidental overlaps, low contrast over known solid backgrounds, clipping against an explicit region, and spacing below `minimumSpacing`. Stable findings include rule, severity, figure IDs, measured value, threshold, affected region and a correction suggestion. Known mind-map connectors/labels and contained labels are treated as deliberate relationships. Unknown backgrounds and bounded scan omissions are explicit. Revalidating after an edit removes resolved findings without changing unrelated figures.
- SVG parsing rejects external entities, scripts, event handlers, and external resource references; bounded paths preserve separate subpaths as editable strokes.

### Shared editing and presentation

- `undo` and `redo` use the shared history. `applyEdit` takes the `revision` and `documentId` from `get`, selected stable IDs in `selectionIds`, and complete transforms addressed by `figureId`. Legacy index targets remain accepted when paired with the current document ID and revision. A stale revision or document ID fails without mutation.
- `applyBatch` reports the 1-based failed operation and leaves both memory and the persisted document unchanged. Mixed create/move/resize/style/delete/stack operations commit as one revision and one undo step.
- `exportPng` creates a managed PNG under `canvas/` using the optional `name`. `captureImage` continues to attach a snapshot to the conversation.
- `zoomIn`, `zoomOut`, `fitDrawing`, `resetView`, `panBy` (pixel distances `deltaX` and `deltaY`), `showGrid`, `hideGrid`, `selectMode`, `penMode` and `panMode` request changes in observing desktop sessions. The server queues up to 32 pending requests per document and rejects overflow. A response confirms queuing only. The desktop reports its applied sequence, camera, grid and mode through ReportView. Read appliedView with get to verify execution. Opening another document invalidates pending requests and late reports. Changes during gestures wait until release or cancellation.
- Neither presentation requests nor tool grants are saved in the drawing. Local files still require explicit user import.
