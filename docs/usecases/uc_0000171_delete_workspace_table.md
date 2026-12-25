# UC-0000171: Delete a Workspace Table

## Goal

Remove a saved table only after confirming the selected revision.

## Primary Actor

Desktop user.

## Preconditions

- A saved table is open with no unsaved changes.

## Main Flow

1. Select **Delete**.
2. Confirm the named table in the modal, or cancel to keep it.
3. If the table has changed since the confirmation opened, Danny refuses the deletion.

## Result

Only the confirmed table is removed. Existing exports remain available.

## Tool Calls

- `table` with `delete` requires the exact `expectedRevision` from `get`.

## Code Entry Points

- `de.heckenmann.danny.ui.tables.ComposeTablePanel`
- `de.heckenmann.danny.table.WorkspaceTableService`

## Acceptance Criteria

- Cancel leaves the table unchanged.
- A concurrent save prevents deletion of the newer revision.
