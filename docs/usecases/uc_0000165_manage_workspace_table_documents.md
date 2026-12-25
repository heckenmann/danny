# UC-0000165: Create, Read, and Edit Managed Table Documents

## Goal

Let an enabled worker create a structured table that can be found, read, and edited after restarting Danny.

## Primary Actor

An agent configured with the `table` tool.

## Preconditions

- The managed workspace is available.
- The configured agent has the `table` tool and it is not globally disabled.

## Main Flow

1. Call `table` with `create`, a name, optional named columns, and optional rectangular rows of text cells.
2. Danny creates a separate `.table` file in the managed `tables/` directory and returns its file ID.
3. Call `table` with `list` for current names, row and column counts, timestamps, and IDs. A malformed table is marked unavailable without hiding other entries. Use `get` by ID for column definitions and rows.
4. Use the returned `nextOffset`, when present, for the remaining items or rows.
5. To edit cells, call `table` with `update`, the ID, the `expectedRevision` from `get`, and the zero-based cells to replace. Reread the table if the revision has changed.
6. Use the same revision with `addRows`, `removeRows`, `addColumns`, `removeColumns`, or `renameColumn`. Removal indexes refer to the original ordering. New columns start blank in existing rows.
7. Call `table` with `export`, the ID, and a `format` of `csv` or `markdown` to obtain bounded formatted text.
8. To delete a saved table, call `table` with `delete`, the ID, and the exact `expectedRevision` from `get`. A stale revision leaves the table unchanged.

## Result

Table data uses a bounded, versioned JSON format via the existing Kotlin serialization library, without adding a separate spreadsheet engine or schema migration. Files can be reopened independently of process lifetime. The desktop grid and the model tool edit the same managed files. The model’s text export does not create a new managed file. Managed-file metadata stores the ID, MIME type, digest, and timestamp. The name and dimensions come from the verified JSON document so they cannot drift from its saved content.

## Tool Calls

- `table` actions: `create`, `list`, `get`, `update`, `addRows`, `removeRows`, `addColumns`, `removeColumns`, `renameColumn`, `export`, `delete`.

## Code Entry Points

- `de.heckenmann.danny.table.WorkspaceTableTool`
- `de.heckenmann.danny.table.WorkspaceTableService`
- `de.heckenmann.danny.table.TableDocumentCodec`

## Acceptance Criteria

- Creating a second table with the same name does not replace the first.
- An existing table can be read by ID after recreating the service.
- Rectangular rows, byte limits, and schema version are checked.
- The table tool refuses an ID belonging to any other managed file.
- Editing while sorted updates the correct original row.
- Invalid edit batches leave all cells untouched; an old revision cannot overwrite a newer edit.
