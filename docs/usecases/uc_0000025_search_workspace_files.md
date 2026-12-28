# UC-0000025: Search Workspace Files

## Goal

Search workspace file metadata and bounded extracted or textual content from both the files panel and tool calls.

## Primary Actor

Desktop user and enabled sub-agent.

## Preconditions

- Workspace files exist.
- Search query is non-blank.

## Main Flow

1. The user or model provides a search query.
2. The files panel searches the current directory or the workspace snapshot and applies presentation-only extension, inclusive size, an optional inclusive from/through range using the physical filesystem modification date, and dot-file visibility filters. The from date must not follow the through date. The model invokes the workspace file search tool for persisted search results.
3. Before model-facing search, managed metadata is reconciled against a bounded filesystem snapshot (UC-0000026), then searched case-insensitively.
4. Text files and cached/extractable PDF text are searched within configured limits when using the service/tool search path. PDF extraction stops at its text-output budget rather than collecting the whole document first.
   The explicit PDF extraction tool keeps empty text separate from its diagnostic and recommends OCR first for an image-only scan.
5. Matching records are returned with compact snippets.

## Result

Users and agents can find relevant workspace files without loading all file contents into global context.

Managed `list`, `glob`, `grep`, and `search` accept a workspace-relative directory such as `docs` or `docs/`. Use an empty path for the workspace root; an absolute path or a parent segment is rejected. Native path separators in scopes and stored metadata are normalized to slash-separated paths. Managed search applies the directory scope before limiting matches.

## Tool Calls

- `workspace:file` with action `search` searches managed workspace metadata and bounded content.

## Code Entry Points

- `de.heckenmann.danny.workspace.WorkspaceFileService.searchFiles`
- `de.heckenmann.danny.agent.tools.WorkspaceFileTool`
- `de.heckenmann.danny.ui.files.FilesPanel`

## Acceptance Criteria

- Search does not read unbounded file content.
- Results identify match type and file metadata.
- Empty queries are rejected.
- Search results report when content metadata is incomplete; an entry-limit failure provides an actionable explicit-sync path rather than silently returning stale results.
- The files panel filter is non-mutating and can be cleared without changing workspace metadata.
- Files-panel modification-date filtering and sorting use the physical file modification timestamp supplied by the server, not the metadata-record update time.
- The optional from and through modification dates are inclusive in the local timezone, and an inverted range cannot be applied.
