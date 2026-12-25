# UC-0000066: Capture Canvas PNG

## Goal

Let the user capture the current editable canvas as a managed PNG workspace file.

## Primary Actor

Desktop user.

## Preconditions

- Canvas panel is visible.
- Workspace file persistence is available.

## Main Flow

1. The user selects **Export PNG** from **Canvas actions** and enters or accepts a filename in the dialog.
2. The user confirms **Export PNG**.
3. The current toolkit-neutral canvas state is rendered to PNG bytes.
4. The PNG is saved as a managed workspace file. The canvas status shows the saved path or an actionable error.
5. The user can open Files through **Browse workspace files** to find the image under `canvas/`.
6. If capture or file creation fails, the canvas remains available and the user can retry the export.

## Result

The current canvas can be inspected and reused as a PNG image in the managed workspace.

Model-only visual inspection uses the read-only `canvas` `inspect` action in UC-0000033. It does not create an exported workspace file; `captureImage` remains the explicit conversation-history attachment action in UC-0000032.

## Tool Calls

- None.

## Code Entry Points

- `de.heckenmann.danny.ui.canvas.CanvasPanel`
- `de.heckenmann.danny.canvas.InMemoryCanvasService`
- `de.heckenmann.danny.canvas.CanvasPngRenderer`
- `de.heckenmann.danny.canvas.CanvasCaptureLimits`
- `de.heckenmann.danny.workspace.WorkspaceFileService`

## Acceptance Criteria

- The capture action writes a managed PNG workspace file.
- The written file is valid PNG bytes.
- The capture is rendered from toolkit-neutral canvas data instead of UI chrome or selection handles.
- The UI capture action is disabled until a non-blank PNG filename is available.
- A failed export shows an error in the canvas status and leaves export available for retry. If rendering fails, no workspace file is created.
- Capture uses the same bounded Skia renderer as immutable conversation snapshots
  (UC-0000032): actual glyphs/images, authorized managed image bytes, aspect-preserving
  scaling, at most 4096 pixels per dimension and 4,194,304 pixels overall. Decoder
  dimensions are checked before bitmap allocation and decoding must succeed before
  drawing. Text wraps to the figure width with a two-line limit and ellipsis.
  Oversized, corrupt or incomplete input returns an actionable error and does not
  mutate the editable document.
- Imported images are resolved to registered workspace files and read through a
  single revision-checked session in bounded ranges. The 8 MiB encoded input
  limit applies before any image buffer is allocated.
