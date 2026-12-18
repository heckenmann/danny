/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

/** Detailed, on-demand reference for the model-facing Canvas tool. */
internal object CanvasToolHelp {
    val reference =
        """# Canvas tool

Use this reference after `tool_help` lists `canvas`. Each JSON object is a separate call; code blocks group related workflows.

## Safe editing workflow

1. Call `get` first. It returns the current revision, document ID, figures, indices, stable figure IDs, selection and view state.
2. Use canvas coordinates for drawing and geometry. Indices are only valid for the snapshot that returned them. For style, stacking and layer changes, pass that snapshot's `revision`, `documentId` and stable `selectionIds`/`figureId`.
3. If an edit fails because its revision or document is stale, call `get` again, inspect what changed, then rebuild the intended edit using the new IDs and revision. Do not retry old indices or blindly replay an edit against a changed document.
4. Read the result after editing to verify the current scene. View requests are queued: `get` distinguishes pending `viewRequests` from the applied camera, grid and mode.

## Actions and inputs

| Actions | Inputs and behavior |
| --- | --- |
| `get`, `inspect` | `get` is read-only and is the default action. Keep the legacy full snapshot with no `query`; use `query:{detail:"summary"}`, `query:{detail:"selected",fields:[...]}`, or `query:{detail:"full"}` with optional filters and `limit` (1–100) for bounded pages. Filters include stable `ids`, `types`, `selectionOnly`, `nameContains`, `filterBounds:{x,y,width,height}` in canvas coordinates and deterministic `order:"drawOrder"|"id"`. Set `query.includeGeometry:true` to receive rotated, stroke-aware per-figure bounds, document and selection bounds, and the measured viewport. Coordinate units are canvas units; origin is document `(0,0)`, x increases right, y increases down, and rotation is around the figure center. Screen coordinates map as `screen = world * scale + offset`; inverse mapping is `world = (screen - offset) / scale`. Set `query.freeSpace:{width,height,margin?}` to request up to nine candidate rectangles inside current visible world bounds; candidates are omitted when that view is stale, hidden or unavailable. The viewport includes surface pixels, scale, screen offset, and a `current`, `stale`, `hidden` or `unavailable` status. Copy `nextCursor` unchanged to continue the same revision; a stale cursor or changed filter requires a fresh query. Summary includes a short text/name excerpt but omits freehand points; selected fields are restricted to the documented figure fields. Pages report total matches, returned count and truncation. `inspect` is also read-only; optional `revision` rejects a stale preview. Optional `region` is `{x,y,width,height}` in full-capture pixels. Vision-capable models receive a bounded transient preview on the next model step; other models receive bounded geometry. |
| `validateLayout` | Read-only checks for the current revision. `validation` may include `expectedRevision`, `documentId`, `scope:{figureIds?,region?}` (canvas units), and `minimumSpacing`. Findings include stable IDs, rule/severity, measurement, threshold, affected region and suggestion. Partial scans report `complete:false` and `skippedChecks`; uncertain backgrounds return `contrastUnknown`. |
| `changesSince` | Reads committed edits from either the user or model after a document-scoped sequence cursor. Provide `documentId` and `afterSequence` (start at 0); continue with `nextSequence`. A changed document, expired history or invalid cursor returns `resyncRequired` with a reason. Results contain stable IDs and operation metadata, never figure payloads. |
| `drawText`, `drawRect`, `drawLine`, `drawStroke`, `drawCircle` | Text and rectangles require `x,y`; rectangles also require `width,height`. Lines require `x1,y1,x2,y2`. Strokes require `points:[{x,y},...]`. Circles require `centerX,centerY,radius`. Defaults: text `#24292f`, line/stroke `#1f6feb`, rectangle/circle fill `#ffffff`, stroke width 2. |
| `updateText` | Replaces one existing text figure or mind-map node label by stable `figureId`. Requires `text`, `revision` and `documentId` from the same current `get`; text is limited to 32,768 characters. It preserves geometry, color, rotation, layer and identity, and supports undo/redo. |
| `measureText` | Read-only Skia paragraph measurement. Requires `text`; optional `width` wraps in canvas units and `fontSize` defaults to 16 px (range 1–256). Returns width, height, longest line, first-line alphabetic baseline from the top, line count, overflow and truncation. Uses the platform default font fallback and matches PNG paragraph layout; desktop DrawBox/Compose may use different font metrics. Inputs are capped at 32,768 characters. |
| `editConnector` | Atomically creates free or shape-bound arrows (`CREATE`), connects two stable figure IDs (`CONNECT`), reconnects one endpoint (`RECONNECT`), or detaches one/both endpoints (`DETACH`). Endpoints bind to rectangles, circles, or mind-map node cards. Every edit requires the current `revision` and `documentId`. `CREATE` also needs `start` and `end`; optional `startFigureId`/`endFigureId` bind endpoints. `CONNECT` needs both stable IDs. Reconnect/detach needs `connectorId` and optionally `endpoint` (`START` or `END`). Colors and stroke patterns (`solid`, `dashed`, `dotted`) are preserved in editable documents. |
| `select`, `selectAt`, `moveFigure`, `resizeFigure`, `deleteSelectedFigures` | `select` uses `index` or `indices` from the latest `get`; `indices` takes precedence. `selectAt` needs `x,y`. `moveFigure` needs `index,deltaX,deltaY`. `resizeFigure` needs `index,width,height`. Delete acts on the current selection and is destructive. |
| `applyEdit` | Requires `edit` with the current `revision`; include `documentId`, `selectionIds` and complete transforms as needed. A transform needs `x,y,width,height` and `figureId` (legacy `index` is accepted with the current revision/document). Optional rotation is in degrees; line/freehand points are relative to the figure origin and `bend` is relative to the line midpoint. `selectionOperation` accepts alignment, distribution, matching width/height, `GROUP`, `UNGROUP` or `DUPLICATE`; it is atomic with undo and persistence. Distribution without `spacing` uses equal non-overlapping gaps between the outer figures; explicit `spacing` is a non-negative canvas-unit gap and keeps the first spatial figure anchored. Match-size operations use `referenceFigureId` or the first selected figure. Duplicate offsets default to 16 canvas units. Grouped figures move and stack as one layer; duplicating a selection assigns fresh IDs and remaps connector references among copied figures. Mind-map figures must be edited with mind-map actions. |
| `applyBatch` | Applies 1–50 ordered create/move/resize/delete/style/stack operations atomically from the current `revision` and `documentId`. Create operations declare a unique `localId`; later edits may target it with `localRef`. Existing figures use `figureId`. A failure reports the operation number and leaves the document unchanged. The batch is one revision and one undo step; the compact result includes `resolvedLocalIds`. |
| `setStyle` | Requires current `revision`, `documentId`, non-empty stable `selectionIds`, and at least one of `color`, `strokeColor`, or `clearStroke`. `color` maps to fill/text/line color by figure type. Use `#AARRGGBB` for alpha. Set `clearStroke:true` to remove selected shape outlines. Unsupported figure IDs are returned in `skippedIds`. |
| `getLayers`, `setLayerName`, `moveLayers` | `getLayers` lists front-to-back stable IDs and display names; members with the same `groupId` form one layer group. Pass all member IDs in `selectionIds` to act on a full group. Name/move calls require current `revision` and `documentId`; `setLayerName` also requires `figureId`. `displayName` is optional; an empty or omitted name clears it. `moveLayers` requires `selectionIds`; `beforeFigureId` inserts immediately in front of that layer, and omitted/null sends the selection to the back. |
| `bringToFront`, `bringForward`, `sendBackward`, `sendToBack` | Require current `revision`, `documentId` and stable `selectionIds`. These change stacking order, preserving the selected objects' relative order. |
| `undo`, `redo`, `clear` | Undo/redo use shared canvas history. `clear` removes all figures. Add `resultMode:"compact"` to a supported drawing mutation to return only the new revision/document ID, changed and removed stable IDs, affected bounds and any warnings. Omit it to preserve the legacy full result. |
| `zoomIn`, `zoomOut`, `fitDrawing`, `resetView`, `showGrid`, `hideGrid`, `selectMode`, `penMode`, `panMode`, `connectorMode`, `panBy` | Queue a request for observing desktop sessions; a successful response confirms queuing, not application. `connectorMode` switches the editor to the connector tool for drawing attached arrows. `panBy` requires `deltaX,deltaY` in canvas pixels. Use `get` to verify applied state and pending requests. |
| `importSvg` | Supply exactly one of inline `svg`, managed workspace `id`, or managed relative `path`. One call appends all converted figures and returns fidelity warnings. Supported geometry is `rect`, `circle`, `ellipse`, `line`, `path`, `polyline`, `polygon` and `text`; `svg`, `g` and `tspan` are traversed. |
| `insertImage` | Supply a managed workspace `id` or relative `path`. Paths outside the managed workspace are rejected. |
| `saveDocument`, `openDocument`, `exportPng`, `captureImage` | `saveDocument` writes editable `.canvas` JSON under `workspace/canvas/`; optional `name` defaults to `canvas.canvas`. `openDocument` takes a managed `id` or `path`. `exportPng` writes a managed PNG file; optional `name` defaults to `canvas-capture.png`. `captureImage` saves an immutable image attachment to conversation history; optional `format` defaults to `png`. These are distinct destinations and effects. |
| `createMindMap`, `addMindMapChild`, `addMindMapSibling`, `updateMindMapNode`, `removeMindMapNode`, `reparentMindMapNode`, `toggleMindMapCollapsed`, `relayoutMindMap`, `clearMindMaps` | Create with nested `root:{text,notes?,marker?,style?,children?}`. Other targeted actions use stable `mindMapId`/`nodeId` returned by `get`; add actions also need `text`, and reparent needs `parentId`. Update changes only supplied `text`, `notes`, `marker`, or `style`. Remove deletes that node and descendants. Collapse/relayout target the supplied map, or the only map when `mindMapId` is omitted; clear removes all maps. The server assigns node IDs and deterministic layout. |

Selectable figure fields are `type`, `x`, `y`, `width`, `height`, `content`, `color`, `strokeWidth`, `points`, `strokeColor`, `rotation`, `bend`, `startBinding`, `endBinding`, `strokeStyle`, `mindMapId`, `mindMapNodeId`, `mindMapRole`, `displayName` and `groupId`. `id` and `index` are always included for selective pages. Detailed pages cap each string at 2,000 characters and each point list at 256 points; the result reports truncation and the original point count when points were clipped.

Batch operations use `x,y,width,height,text,color,fillColor,strokeColor,strokeWidth,points` as needed for creates; lines use `x1,y1,x2,y2`, circles use `centerX,centerY,radius`, and strokes use ordered `points`. Targeted operations provide exactly one of `localRef` or `figureId`; `move` also needs `deltaX,deltaY`, `resize` needs `width,height`, `setStyle` needs a style field, and `stack` needs `stackingAction` (`BRING_TO_FRONT`, `BRING_FORWARD`, `SEND_BACKWARD`, or `SEND_TO_BACK`). Batch geometry/style/delete operations accept regular figures; use `applyEdit` or mind-map actions for semantic mind-map figures.

### SVG fidelity and safety

Import flattens path commands and keeps paths as editable freehand strokes; filled paths retain their stroke only and return a warning. Translate, scale, rotate and matrix transforms are handled. Rotated/skewed rectangles and ellipses become axis-aligned bounds; unsupported transforms are ignored with a warning. Group IDs are not retained, group children remain separate figures, unsupported elements are skipped with warnings, and definitions, clips, masks, filters, gradients, patterns, markers and styles are skipped. Text uses a Canvas font fallback; requested SVG font families and stroke caps/joins are replaced, while unsupported color values fall back without a warning. External entities, scripts, event handlers, external resource references, oversized input and excessive geometry are rejected; import does not fetch external resources.

### Examples

Read before editing, then create and verify a rectangle:
```json
{"action":"get"}
{"action":"changesSince","documentId":"doc-1","afterSequence":0,"limit":50}
{"action":"drawRect","x":100,"y":80,"width":240,"height":120,"fillColor":"#FFDCEBFA","strokeColor":"#FF2563EB"}
{"action":"get"}
```

Query a large drawing and request a compact mutation result:
```json
{"action":"get","query":{"detail":"summary","types":["stroke","text"],"selectionOnly":true,"limit":20}}
{"action":"get","query":{"detail":"selected","fields":["type","x","y","width","height","color"],"ids":["figure-1"]}}
{"action":"moveFigure","index":3,"deltaX":20,"deltaY":0,"resultMode":"compact"}
```
For the next page, send another `get` with the exact `nextCursor` returned by the preceding query.

Other primitive and geometry edits:
```json
{"action":"drawText","text":"Decision","x":120,"y":90,"color":"#24292f"}
{"action":"drawLine","x1":100,"y1":200,"x2":300,"y2":400,"color":"#1f6feb","width":2}
{"action":"drawStroke","points":[{"x":100,"y":200},{"x":150,"y":250}],"color":"#1f6feb","width":2}
{"action":"drawCircle","centerX":200,"centerY":200,"radius":50,"fillColor":"#ffffff"}
{"action":"editConnector","connectorEdit":{"action":"CONNECT","revision":12,"documentId":"doc-1","startFigureId":"figure-1","endFigureId":"figure-2","color":"#1f6feb","strokeStyle":"solid"}}
{"action":"select","indices":[0,1]}
{"action":"selectAt","x":100,"y":200}
{"action":"moveFigure","index":0,"deltaX":50,"deltaY":30}
{"action":"resizeFigure","index":0,"width":200,"height":100}
{"action":"applyEdit","edit":{"revision":12,"documentId":"doc-1","selectionIds":["figure-1"],"transforms":[{"figureId":"figure-1","x":120,"y":80,"width":240,"height":120,"rotation":15}]}}
{"action":"applyEdit","edit":{"revision":12,"documentId":"doc-1","selectionIds":["figure-1","figure-2","figure-3"],"selectionOperation":{"action":"DISTRIBUTE_HORIZONTAL","spacing":24}}}
{"action":"applyEdit","edit":{"revision":13,"documentId":"doc-1","selectionIds":["figure-1","figure-2"],"selectionOperation":{"action":"GROUP"}}}
{"action":"bringToFront","revision":12,"documentId":"doc-1","selectionIds":["figure-1"]}
{"action":"undo"}
{"action":"redo"}
{"action":"deleteSelectedFigures"}
{"action":"insertImage","id":"managed-image-id"}
{"action":"openDocument","id":"managed-canvas-id"}
{"action":"clear"}
```

Validate geometry and readability before exporting:
```json
{"action":"get"}
{"action":"validateLayout","validation":{"expectedRevision":12,"documentId":"doc-1","scope":{"region":{"x":0,"y":0,"width":1200,"height":800}},"minimumSpacing":16}}
```

Create and edit related figures as one atomic batch:
```json
{"action":"applyBatch","batch":{"revision":12,"documentId":"doc-1","operations":[{"action":"createRect","localId":"card","x":100,"y":80,"width":240,"height":120,"fillColor":"#FFDCEBFA"},{"action":"move","localRef":"card","deltaX":20,"deltaY":10},{"action":"setStyle","localRef":"card","color":"#FF2563EB"}]}}
```
Supported operation actions are `createText`, `createRect`, `createCircle`, `createLine`, `createStroke`, `move`, `resize`, `delete`, `setStyle` and `stack`. Use `get` again after a stale revision or failed batch before rebuilding the edit.

Use IDs and revision returned by `get` to restyle, rename and reorder:
```json
{"action":"getLayers"}
{"action":"setStyle","revision":12,"documentId":"doc-1","selectionIds":["figure-1"],"color":"#FFDCEBFA","strokeColor":"#FF2563EB"}
{"action":"setLayerName","revision":12,"documentId":"doc-1","figureId":"figure-1","displayName":"Header"}
{"action":"moveLayers","revision":12,"documentId":"doc-1","selectionIds":["figure-1"],"beforeFigureId":"figure-2"}
```

Import a complete drawing once; inspect its warnings and verify with `get`:
```json
{"action":"importSvg","svg":"<svg viewBox=\"0 0 100 60\"><rect x=\"5\" y=\"5\" width=\"90\" height=\"50\" fill=\"#dceeff\"/><path d=\"M10 10 L90 50\" fill=\"none\" stroke=\"#246\"/></svg>"}
{"action":"get"}
```

Create a mind map in one call; use the returned stable IDs for later edits:
```json
{"action":"createMindMap","root":{"text":"Planning","children":[{"text":"Research"},{"text":"Delivery"}]}}
{"action":"addMindMapChild","mindMapId":"map-1","nodeId":"node-1","text":"Interview users"}
```

Queue camera changes and check whether the desktop applied them:
```json
{"action":"fitDrawing"}
{"action":"panBy","deltaX":40,"deltaY":-20}
{"action":"get"}
```

Choose the output destination deliberately:
```json
{"action":"saveDocument","name":"planning.canvas"}
{"action":"exportPng","name":"planning.png"}
{"action":"captureImage","format":"png"}
```

All examples are subject to runtime validation. A failed action returns a tool error; it does not confirm that a queued view request was applied."""
}
