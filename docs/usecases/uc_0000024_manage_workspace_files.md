# UC-0000024: Manage Workspace Files

## Goal

Let the user list, rename, delete, refresh, copy metadata, and open supported managed workspace files.

## Primary Actor

Desktop user.

## Preconditions

- Managed workspace metadata exists or can be synchronized.
- The files panel is visible.

## Main Flow

1. The user opens the files panel.
2. The panel lists direct child folders and files in a virtualized list. Items have stable row IDs and retain their scroll position across ordinary metadata refreshes. Reconciliation runs off the UI thread; if it fails, the panel keeps the last visible snapshot and offers Retry refresh without running an explicit filesystem synchronization.
3. The user navigates with folders, breadcrumbs, the parent action, or Back/Forward. A click selects a file or folder; a double click or Enter opens a folder or activates the available in-app viewer for Canvas, images, PDFs and text. Opening a folder clears the search. Back restores the query and search scope.
4. The user searches for file and folder names in the current folder.
   The search field's scope button includes matching relative folder paths from the workspace snapshot without changing the current folder.
   Cross-folder matches show workspace-relative paths, including matching active downloads. The sort menu orders by name, size, type or modification time; folders stay grouped above files.
5. The user selects actions from the file or folder context menu. Selected folders include their descendants exactly once for copy, move, deletion and size totals. Copy and Cut capture the current selection for Paste, and Duplicate creates a copy with a different name. The toolbar provides synchronization.
6. Rename opens an internal dialog instead of showing inline rename fields on every row.
7. Copy metadata places path, MIME type, size, and the SHA-256 when calculated on the clipboard. The panel marks files whose content type and digest have not yet been checked.
8. For canvas files, the user can open the document into the current editable canvas.
9. For PNG, JPEG, and GIF files, the user can open a bounded in-app image preview. The UI reads the managed file through a revision-bound range session and decodes it off the UI thread; unsupported, malformed, or oversized images show a retryable error. Text and Markdown use the existing read-only text editor preview, and PDFs use the PDF preview.
10. For delete actions, the UI shows an internal confirmation modal before removing the managed file.
11. The file service deletes the physical file when it still exists and always removes its metadata, including stale metadata for an already-missing file.
12. The panel refreshes its view.
13. Workspace mutations are added as passive system messages in the conversation; they
    do not start the main agent. Lifecycle noise is retained for audit but classified
    as `AUDIT_ONLY`; compact completions and failures can contribute to the next
    provider context.

## Result

Workspace files can be managed without leaving the application.

## Tool Calls

- `workspace_file` (internal ID `workspace:file`) with `{"action":"list"}` lists managed files and directories, including empty directories. Omitted `action` also lists.
- `workspace_file` with `{"action":"search","query":"...","entryType":"file","mimeType":"..."}` filters file matches. Omit the optional filters to search both files and directories.
- `workspace_file` with `{"action":"delete","id":"..."}` deletes a managed workspace file through the server-owned file service.
- `workspace_file` with `{"action":"deleteDirectory","path":"...","recursive":true}` deletes a directory and its descendants only when recursion is explicitly requested. The default is `false`.
- For a model-driven text replacement, first call `workspace_file` with `{"action":"readText","path":"report.txt","includeRevision":true}`. Then use `writeText` with `writeIntent:"replace"` and the returned value as `expectedRevision`. An unqualified `writeText` never replaces an existing file.
- The workspace file schema and supported actions come from the same annotated input
  contract. Tool Help and the manual show parameters and examples; the handler still
  checks permissions for the selected root.

## Code Entry Points

- `de.heckenmann.danny.ui.files.FilesPanel`
- `de.heckenmann.danny.ui.modal.composeModalHost`
- `de.heckenmann.danny.ui.components.ActionIconButton`
- `de.heckenmann.danny.workspace.WorkspaceFileService`
- `de.heckenmann.danny.knowledge.WorkspaceFileStore`

## Acceptance Criteria

- Alt+Up opens the parent folder from a focused result and keeps it in the navigation history. It does not intercept keys in the search field.
- Rename selects the file name stem so typing preserves its extension by default. For folders, the complete name is selected.
- With a workspace file row selected and focused, F2 opens its rename dialog and Delete (or Command+Backspace) opens its deletion confirmation. These shortcuts do not act on locked rows or while focus is in search or another control.
- Canvas documents can be reopened from the files panel.
- PNG, JPEG, and GIF previews read no more than 16 MiB, reject decoded dimensions above 8,192 pixels per side or 16,777,216 pixels total, and scale the result to at most 1,536 pixels per side. The preview action is absent for unsupported formats; failed reads and decodes do not prevent using Open With.
- Delete removes both managed file and metadata after internal modal confirmation, or removes stale metadata when the physical file is already absent. Directory deletion rejects non-empty directories unless `recursive=true` is explicit and never accepts the workspace root.
- File properties show the stored name, type, size, and timestamps without reading contents or exposing the original source path.
- Copy actions never expose raw secret values.
- Search and metadata filters only affect the visible list; they do not mutate workspace metadata.
- The metadata filter combines an extension, inclusive byte bounds, and an earliest filesystem modification date.
  Active transfers and folder navigation remain available while these file filters are applied.
- The same dialog controls visibility of dot-prefixed files and folders, including their contents in recursive search.
- In either search scope, a match on the stored path, original name, or digest keeps the associated transfer controls visible. Hidden ancestor folders hide both files and transfers.
- A retry keeps the same download ID and starts a fresh attempt. Cleanup of the previous attempt cannot remove the retry.
- Each download has separate controls even when several jobs request the same name. Completion reports the stored path. Selection follows a download only when its completion identifies a visible file. Cancelling a download never selects a pre-existing file of the same name. Downloads show Downloading, Paused, Finalizing, or Failed state in their containing row. A delayed pause cannot block a finalizing download. Active transfers expose pause, resume, and cancel; failed transfers expose Retry and Dismiss. Opening is unavailable until registration completes.
- Files dropped from the desktop are streamed into the current folder, the targeted folder row, or the targeted breadcrumb.
  Pending imports show progress and cancellation in the destination listing.
- Drag a workspace file or folder to a folder row or breadcrumb to move it. Dragging a selected item carries the selection.
  Holding over an eligible destination opens it after a delay. Escape cancels the gesture.
- For a move to a new name across filesystems, the destination receives the copied revision. If Danny detects
  a later write through an open handle before cleanup, it preserves that version at the old name or, if occupied,
  in the recovery folder named in the activity. Close other editors before moving a file: writes after the final
  revision check cannot be guaranteed to survive.
- When a copy or move meets an occupied file name, the dialog offers Keep both, Skip, and Cancel remaining.
  Replace is available for a verified managed file or directory and requires confirmation for the displayed revision.
  A folder cannot replace itself or one of its parents. Use Keep both to choose a different name.
  Directory replacement verifies the complete bounded tree without following links. If registration fails,
  Danny only removes an unchanged copy. A changed copy stays at the destination or, when an original must
  be restored, in the `recovery` subfolder of the server data directory’s `.danny-folder-copy-*` staging folder.
  Moving with Replace also preserves detected late writes at the source name or, if occupied, as
  `original` inside a sibling `.danny-workspace-staging-v1-*` folder.
- **Open with…** hands a temporary copy of a completed document to an explicitly chosen desktop application.
  See [Open a Workspace File With a Desktop Application](uc_0000163_open_workspace_file_with_desktop_application.md).
- Save As uses the native dialog for a new client-local destination. The workspace
  file is streamed in bounded ranges with progress and cancellation. The completed
  file is published without replacing existing files; if the destination does not
  support atomic publication by hard link, the export fails without a partial result.
- Pausing preserves the partial transfer, resuming continues it, and cancellation removes partial workspace data.
- File mutations are visible in the conversation and become model context only with the next user message.
- Context summaries coalesce repeated operations by normalized path and retain
  actionable failures without copying progress text verbatim.
- Managed reads reject symbolic links in both the file and its ancestors, including
  links targeting another file inside the workspace. Canonical containment is checked
  at resolution time; this is not an OS sandbox against a separate process concurrently
  replacing directories after validation. The workspace root itself cannot be a link.
