# UC-0000026: Sync Workspace Filesystem Metadata

## Goal

Reconcile managed workspace files on disk with database metadata after external changes or previous inconsistencies.

## Primary Actor

Desktop user and enabled sub-agent.

## Preconditions

- The managed workspace directory exists or can be created.
- The workspace file store is available.

## Main Flow

1. The user clicks sync or a model calls the sync action.
2. The service scans regular files under the workspace root.
3. Missing DB records are added.
4. Changed files update size, MIME type, hash, and timestamp using one stable content observation. Cached extracted text is cleared when content changes; stable paths keep their file IDs.
5. After a successful traversal, records for paths still absent are removed only if their metadata revision has not changed. Insert and update operations also check the observed revision instead of overwriting concurrent writes.
6. A reconciliation report is returned.

## Result

Filesystem and database metadata return to a consistent state.

Managed list, model search, glob and grep reconcile a bounded snapshot before
returning a result. Exact file lookups check the requested path independently.
Unchanged file identity, size, modification time and filesystem change time allow reuse of
the last verified content observation; filesystems without a change time are rechecked.
Explicit sync always rechecks content. Concurrent
filesystem operations can invalidate a snapshot after the check.
An implicit pass visits at most 32,768 entries and hashes at most 256 MiB of
changed or previously unobserved content. When the content budget is exhausted,
the pass still records the file identity and size, but leaves its digest and
content-derived type unknown and clears previously extracted text. The user can
request an explicit sync to calculate full metadata. If the entry limit is
reached, the client receives an actionable sync-required error. For large trees,
a just-completed explicit sync supplies a recent full metadata snapshot for up
to five seconds. A direct lookup that changes stored metadata or a new explicit sync
invalidates that grace period. On filesystems without
reusable change-time observations, a later bounded pass may mark content
metadata unknown again. No incomplete scan is used to delete unvisited records.
The scan omits internal unfinished download/transfer files
and private skill revisions. Implicit reconciliation creates no activity or
conversation events and never starts an agent.

## Tool Calls

- `workspace:file` with action `sync` reconciles managed files and database metadata.

## Code Entry Points

- `de.heckenmann.danny.workspace.WorkspaceFileService.syncMetadataWithFilesystem`
- `de.heckenmann.danny.agent.tools.WorkspaceFileTool`
- `de.heckenmann.danny.ui.files.FilesPanel`

## Acceptance Criteria

- Report includes added, updated, removed, and total counts.
- Files outside the managed workspace are ignored.
- The sync does not descend into private skill revisions, follow symbolic links, or start model work.
- Multiple reconciliations do not hash files concurrently; a busy request can retry after the ongoing reconciliation finishes.
- Application-owned file mutations and automatic discovery are serialized for the managed workspace. Extracted-text updates cannot replace a newer metadata revision.
- Existing IDs survive content replacement at the same path and normalization of legacy native separators.
