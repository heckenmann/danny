# UC-0000168: Create and Edit a Workspace Table

## Goal

Build an editable table in the desktop workspace.

## Primary Actor

Desktop user.

## Preconditions

- The managed workspace is available.

## Main Flow

1. Open **Tables** from the workspace rail, command palette, or with **Cmd/Ctrl+8**.
2. Select **New**. Edit the name, column headers, or cells. Add rows or columns as needed; a table with rows must keep at least one column.
3. Select a cell and use **Remove row**, or choose **Remove column** and the header to remove.
4. Use a column’s sort button to cycle through ascending, descending, and original row order. Sorting affects only the view.
5. Drag a header and choose **Apply column order** to move the headers and cells together in the draft.

## Result

Only one table is open; an unsaved-change indicator remains until the draft is saved or discarded.

The grid uses [WWind Table](https://github.com/White-Wind-LLC/table) (Apache-2.0) for native Compose editing and dragging. The desktop smoke test checked column dragging with the project’s Compose and Kotlin versions; Danny controls saved row and column order.

## Tool Calls

- `table` actions: `create`, `update`, `addRows`, `removeRows`, `addColumns`, `removeColumns`, `renameColumn`.

## Code Entry Points

- `de.heckenmann.danny.ui.tables.ComposeTablePanel`
- `de.heckenmann.danny.table.WorkspaceTableService`

## Acceptance Criteria

- Edits while sorted modify the corresponding original row.
- Reordering columns moves their data with their headers.
