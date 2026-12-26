# UC-0000161: Create Canvas Drawing From SVG Via Tool

## Goal

Allow an enabled agent to add a complete SVG drawing to the shared Canvas in one high-level tool call.

## Primary Actor

Enabled agent with the Canvas tool.

## Preconditions

- The agent is authorized to use the Canvas tool.
- Inline SVG or a managed workspace SVG file is available.

## Main Flow

1. The agent generates or selects a complete SVG drawing.
2. The agent calls `canvas` with `action=importSvg` and exactly one of inline `svg`, managed workspace `id`, or managed workspace `path`.
3. The server checks the managed file size before reading or hashing its contents, then validates and converts supported SVG elements using the same importer as the desktop UI.
4. The server appends the figures in one persisted mutation and returns the new snapshot and fidelity warnings.
5. The agent may call `inspect` to review a transient rendered preview when its selected model supports vision, then use low-level Canvas actions for targeted edits.

## Result

The agent creates a multi-element drawing with one import action while each supported primitive remains a normal editable Canvas figure.

## Supported SVG Subset and Fidelity

When present, the root `viewBox` must contain exactly four finite numbers with positive width and height. The importer positions labels using the Canvas font baseline. It warns when it combines `tspan` content into a single label or applies partial group opacity to multiple figures individually, which can make overlaps more opaque.

The importer converts `rect`, `circle`, `ellipse`, `line`, `path`, `polyline`, `polygon` and `text`. It traverses nested `svg`, `g` and `tspan` elements and applies translate, scale, rotate and matrix transforms. Paths are flattened to editable freehand strokes; filled paths therefore lose their fill. Group IDs are not retained, rotated or skewed primitive bounds become axis-aligned, text uses the Canvas font fallback, and stroke caps/joins are replaced. Unsupported color values fall back without a warning. Definitions, clips, masks, filters, gradients, patterns, markers and styles are skipped. The result reports reduced-fidelity warnings. External entities, scripts, event handlers, external resource references, oversized input and excessive geometry are rejected without fetching resources.

## Tool Calls

- `canvas` with `action=importSvg` and exactly one of `svg`, `id`, or `path`.
- Optional `canvas` with `action=get` to inspect the resulting composition before further edits.
- Optional `canvas` with `action=inspect` to send a bounded, revision-labeled preview to the next model step without creating a conversation attachment or workspace file.

## Code Entry Points

- `de.heckenmann.danny.agent.tools.canvas.CanvasTool`
- `de.heckenmann.danny.agent.tools.CanvasToolPortAdapter`
- `de.heckenmann.danny.canvas.svg.SvgImportService`
- `de.heckenmann.danny.canvas.InMemoryCanvasService`

## Acceptance Criteria

- One `importSvg` call can create a complete composition without a sequence of primitive calls.
- Inline SVG, managed file ID, and managed relative path share the same secure conversion path as user imports.
- The response includes the resulting Canvas snapshot and deterministic reduced-fidelity warnings.
- The import is one persisted mutation and selects all newly imported figures.
- The main agent does not receive Canvas tools unless its profile explicitly grants them.
- Unsupported SVG resource access is rejected and bounded geometry cannot exceed configured import limits.
