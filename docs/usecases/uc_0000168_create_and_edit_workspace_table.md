# UC-0000168: Create and Edit a Workspace Table

## Goal

Build an editable table in the desktop workspace.

## Primary Actor

Desktop user.

## Preconditions

- The managed workspace is available.

## Main Flow

1. Open **Tables** from the workspace rail, command palette, or with **Cmd/Ctrl+8**.
2. Select **New** and choose a Danny table or an OpenDocument spreadsheet. Edit the name, column headers, or cells. Danny tables can add rows or columns; a table with rows must keep at least one column. New spreadsheets start with a small editable cell grid.
3. Select a cell and use **Remove row**, or choose **Remove column** and the header to remove.
4. Use a column’s sort button to cycle through ascending, descending, and original row order. Sorting affects only the view.
5. Drag a header and choose **Apply column order** to move the headers and cells together in the draft.

The chooser displays stored filenames so duplicate worksheet titles remain distinguishable. If another action deletes the open table, a clean view closes. Save an unsaved draft as a new document to recover it.

## Import a Table Copy

1. Open **Tables** and choose **Import file** for a local file, **Import from workspace** for a managed file, or **Import shared file** for a file in a granted folder. Danny checks the actual file format, not only the filename.
2. Select a Danny table, OpenDocument spreadsheet, or Excel workbook (up to 2 MiB). Danny detects the format from the file contents, so the filename extension does not determine whether it can be imported. For a workbook, use **Worksheet** to select a sheet and check its dimensions, preview, and warnings.
3. Enter a new table name and choose **Create table copy**, or choose **Cancel** to leave without importing. Open the copy from the table list. Import does not alter the source or any current draft.

A Danny table retains its columns and values. Spreadsheet imports keep displayed cell values and interior blanks, with generated column names and the first row kept as data. They do not retain formatting or merged-cell layout, evaluate formulas, or fetch linked data. Formula cells use stored results, and missing results appear blank. The supported sheet area is 128 rows by 64 columns with up to 1,024 characters per cell; oversized or unreadable sheets are rejected rather than silently truncated. If the first sheet exceeds those limits or the converted document limits, select another sheet before creating a copy. Ungroup grouped ODS rows before opening the sheet. If cells extend beyond the declared columns, the editor refuses to show a partial grid. Import a copy to include those cells within the import limits.

## Result

Only one table is open; an unsaved-change indicator remains until the draft is saved or discarded.

The grid uses [WWind Table](https://github.com/White-Wind-LLC/table) (Apache-2.0) for native Compose editing and dragging. The desktop smoke test checked column dragging with the project’s Compose and Kotlin versions; Danny controls saved row and column order.

OpenDocument spreadsheets are stored as `.ods` files and edited in place with ODFDOM 0.13.0 (Apache-2.0). Their original workbook package is retained so untouched sheets, formulas, and formatting remain intact. Formula cells and covered cells in merged ranges are read-only; worksheet structure and formatting cannot be changed from this grid.

## Tool Calls

- `table` actions: `create`, `update`, `addRows`, `removeRows`, `addColumns`, `removeColumns`, `renameColumn`.

## Code Entry Points

- `de.heckenmann.danny.ui.tables.ComposeTablePanel`
- `de.heckenmann.danny.table.WorkspaceTableService`

## Acceptance Criteria

- Edits while sorted modify the corresponding original row.
- Reordering columns moves their data with their headers.
- Cell text retains the editor’s horizontal inset when switching between display and edit mode.
- Save, import and conflict messages use a fixed two-line footer below the grid. Scroll the footer to read longer messages without shifting the active row.
- Previewing, cancelling, or rejecting an invalid import leaves the source and current table unchanged.
- A confirmed import creates a separate managed table without replacing an existing table.
