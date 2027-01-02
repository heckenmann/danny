# UC-0000169: Open and Save a Workspace Table

## Goal

Reopen managed tables and save changes without overwriting a newer edit.

## Primary Actor

Desktop user.

## Preconditions

- The **Tables** panel is open.

## Main Flow

1. Select **Open** and choose a saved `.table` document or `.ods` spreadsheet.
2. If the current table has unsaved changes, choose whether to save, discard, or stay on the current table.
3. Select **Save** to commit edits to the managed workspace.
4. If the model saves the same table while the panel is clean, the panel reloads it. If there are unsaved local edits, the panel retains them and flags the conflict.

## Result

Saved tables can be reopened after restarting Danny.

ODS edits replace only changed literal cells in the selected worksheet. Formula cells and merged-cell placeholders are read-only. Changes are saved against the exact workbook revision; other worksheets and untouched workbook features remain in the original package.

## Tool Calls

- `table` actions: `list`, `get`, `create`, and revision-guarded edits such as `update`.

## Code Entry Points

- `de.heckenmann.danny.ui.tables.ComposeTablePanel`
- `de.heckenmann.danny.table.WorkspaceTableService`

## Acceptance Criteria

- The panel has at most one open table and opening another never silently discards a draft.
- A stale revision cannot overwrite a newer save.
- **Save and switch** waits for ongoing metadata reconciliation when opening the next table. If that table is missing, the current one stays saved and the error identifies the open step.
- A successful save returns the exact committed revision, even if another writer changes the file before the response arrives.
- An update to a different table does not replace the open table.
