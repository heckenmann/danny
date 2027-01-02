# UC-0000167: Edit and Save a Workspace Text File

## Goal

Save an edited workspace document without silently overwriting a newer version.

## Primary Actor

Desktop user.

## Preconditions

- A complete eligible UTF-8 document is open in the built-in text editor.

## Main Flow

1. The user selects **Edit**, makes changes, then selects **Save**.
2. The server compares the revision the user opened against the current bytes and stages the edit only for that revision.
3. On success the Files panel refreshes the same record, including the updated size and SHA-256, and the editor returns to read-only mode.
4. If the file changed on disk, the user can retain their draft, discard it and load the disk version, or explicitly overwrite the newly observed revision.
5. The server checks that revision again before any overwrite; if the file changed again the editor asks again.
6. **Cancel** returns to the reader; **Close** or Escape closes the dialog. Both paths ask before discarding unsaved edits.

## Result

The workspace file still has the same ID and format metadata, and the published bytes match the saved draft.

## Tool Calls

- None for the desktop save. The agent uses its existing workspace tool rather than opening or manipulating the desktop modal.

## Code Entry Points

- `de.heckenmann.danny.ui.files.workspaceTextEditorModal`
- `de.heckenmann.danny.protocol.WorkspaceFilePort.saveEditorText`
- `de.heckenmann.danny.workspace.WorkspaceFileService.saveEditorText`
- `de.heckenmann.danny.workspace.TextWritePublication`

## Acceptance Criteria

- A stale save does not clobber newer bytes.
- The overwrite action applies only to the refreshed revision and refuses a partial preview.
- Invalid Unicode and text above the byte limit cannot be saved.
- The row refreshes immediately after a complete save.
