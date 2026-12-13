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
3. The canvas service applies the requested operation to the current canvas state; `importSvg` converts one complete SVG into a single appended Canvas mutation.
4. For document actions, the service reads or writes managed `.canvas` workspace files.
5. The tool returns the updated, inspected, saved, or loaded canvas state.

## Result

Agents can create, select, move, resize, delete, save, open, import, or capture visual content while the main agent remains limited to orchestration.

## Tool Calls

- `canvas` actions: `get` (default), `inspect`, `clear`, `drawText`, `drawRect`, `drawLine`, `drawStroke`, `drawCircle`, `importSvg`, `insertImage`, `select`, `selectAt`, `moveFigure`, `resizeFigure`, `deleteSelectedFigures`, `setStyle`, `getLayers`, `moveLayers`, `bringToFront`, `bringForward`, `sendBackward`, `sendToBack`, `undo`, `redo`, `saveDocument`, `openDocument`, `captureImage`.
- `inspect` is read-only. For a confirmed vision-capable selected model, it sends a bounded PNG (optionally cropped in full-capture pixel coordinates) only in the next provider continuation. It reports the render scale and warnings (currently none). For text-only or unknown capability, it returns a bounded geometry summary. Its image is not persisted in chat history, tool results, logs, or the workspace. An optional expected revision rejects stale requests.
- `captureImage` remains the explicit action that stores an immutable PNG in conversation history; `exportPng` remains the action that creates a managed workspace file.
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
- One `createMindMap` call creates and persists a complete nested hierarchy; other mind-map actions preserve stable node IDs and reject invalid parent changes without modifying the document.
- `importSvg` accepts exactly one inline SVG, managed workspace file ID, or managed workspace path and returns the resulting snapshot with fidelity warnings.
- SVG parsing rejects external entities, scripts, event handlers, and external resource references; bounded paths preserve separate subpaths as editable strokes.

### Shared editing and presentation

- `undo` and `redo` use the shared history. `applyEdit` takes the `revision` and `documentId` from `get`, selected stable IDs in `selectionIds`, and complete transforms addressed by `figureId`. Legacy index targets remain accepted when paired with the current document ID and revision. A stale revision or document ID fails without mutation.
- `exportPng` creates a managed PNG under `canvas/` using the optional `name`. `captureImage` continues to attach a snapshot to the conversation.
- `zoomIn`, `zoomOut`, `fitDrawing`, `resetView`, `panBy` (pixel distances `deltaX` and `deltaY`), `showGrid`, `hideGrid`, `selectMode`, `penMode` and `panMode` request changes in observing desktop sessions. The server queues up to 32 pending requests per document and rejects overflow. A response confirms queuing only. The desktop reports its applied sequence, camera, grid and mode through ReportView. Read appliedView with get to verify execution. Opening another document invalidates pending requests and late reports. Changes during gestures wait until release or cancellation.
- Neither presentation requests nor tool grants are saved in the drawing. Local files still require explicit user import.
