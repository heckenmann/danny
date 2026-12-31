# UC-0000166: Open a Workspace File in the Text Editor

## Goal

Read text stored in the workspace without opening an external editor.

## Primary Actor

Desktop user.

## Preconditions

- The file is in the managed workspace and has a persistent ID.
- The file has an eligible text MIME type or extension and is not a specialized Canvas or drawing document.

## Main Flow

1. The user selects **Open in text editor** in the Files panel.
2. The desktop requests a bounded snapshot by file ID. The server verifies the content is UTF-8 rather than trusting its name.
3. The modal opens in read-only mode. Markdown is rendered in the built-in viewer; other formats show their text.
4. A file beyond the editor limit opens as a read-only preview. Complete eligible documents can be edited with **Edit**.

## Result

The user can inspect the selected document while staying in the Files panel.

## Tool Calls

- `workspace:file` with `{"action":"open-in-editor","id":"<workspace file ID>"}` returns editor metadata without opening a desktop modal or sending its contents to the model.

## Code Entry Points

- `de.heckenmann.danny.ui.files.WorkspaceFileRow`
- `de.heckenmann.danny.ui.files.workspaceTextEditorModal`
- `de.heckenmann.danny.workspace.readForEditor`
- `de.heckenmann.danny.protocol.WorkspaceFilePort.readEditorText`

## Acceptance Criteria

- Eligible text files have an editor action; specialized documents and non-text files retain their existing actions.
- Both menus check the bounded UTF-8 snapshot off the UI thread when a visible file revision changes. A text MIME type or digest alone does not establish eligibility. Previewing a large document must not hash it in full.
- The editor starts read-only, does not expose host paths, and does not display malformed UTF-8 as editable text.
- The default maximum complete document size is 1 MiB. A preview never has a write revision.
