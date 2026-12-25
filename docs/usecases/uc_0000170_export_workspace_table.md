# UC-0000170: Export a Workspace Table

## Goal

Export a saved table to CSV or Markdown.

## Primary Actor

Desktop user.

## Preconditions

- A saved table is open with no unsaved changes.

## Main Flow

1. Select **Export** and choose **CSV** or **Markdown**.
2. Danny exports the exact saved revision to a new file under `exports/` and displays its workspace-relative path.

## Result

The exported file is available in the managed workspace; no other export is overwritten.

## Tool Calls

- `table` with `export` returns formatted text, not a managed file.

## Code Entry Points

- `de.heckenmann.danny.ui.tables.ComposeTablePanel`
- `de.heckenmann.danny.table.WorkspaceTableService`

## Acceptance Criteria

- Export rejects a stale revision.
- Existing exports are not overwritten.
