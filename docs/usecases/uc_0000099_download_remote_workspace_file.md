# UC-0000099: Download a Remote Workspace File

## Goal

Allow an enabled agent to download a remote file of any size into the server-managed workspace.

## Primary Actor

Main agent or enabled sub-agent.

## Preconditions

- `workspace:download` is enabled for the agent.
- The source uses `http`, `https`, `ftp`, `sftp`, or `scp`.
- The destination is a workspace-relative directory.

## Main Flow

1. The model calls `workspace:download` with a source and optional directory or filename.
2. The server validates the URI, destination, and public network target.
3. The selected protocol adapter streams the response into a temporary workspace file.
4. The server detects the MIME type from a bounded prefix of the content.
5. The temporary file is atomically moved to a unique final name and registered in workspace metadata.
6. The tool returns the managed ID, relative path, MIME type, size, and SHA-256 hash.

While the transfer is active, its workspace-relative destination occupies one row in the Files
panel. A download row shows transferred bytes, a progress bar, percentage when the size is
known, and a smoothed rate and estimated time remaining on wider layouts when measurable.
Progress hints coalesce and refresh only the active transfers; terminal changes reconcile the
folder listing. For an unchanged destination path, selection survives the transition to a
regular file. If publishing requires a collision suffix, the finished file appears at its actual
new path. File actions are unavailable in the transfer row.

The user can pause, resume, or cancel an active download; cancellation removes the temporary
workspace file and no managed record is created. A transfer enters Finalizing while content is
validated and registered. A failed transfer remains in the Files row with a safe failure summary,
Retry, and Dismiss actions. Retry reuses the server-held validated request and starts a fresh
transfer; dismiss removes the failed row. Failures also remain in conversation notifications.

Each lifecycle transition is also persisted as a system notification in the
conversation. Start, pause, resume, cancellation, and progress notifications are
audit-only; completion and failure records include structured path, byte, MIME,
SHA-256, validation, and status metadata where available. A completed download
notification tells the main agent that the managed file is available for subsequent
tool calls on the next user turn.

## Alternate Flows

- Missing directory defaults to `workspace/downloads`.
- Existing names receive a deterministic numeric suffix.
- Redirects, credentials embedded in sources, private network targets, unsupported protocols, failed authentication, and partial transfers are rejected without registering a file.

## Result

The downloaded file is available to existing workspace tools without exposing an arbitrary server filesystem path.

The Files panel runs pause, resume, and cancel off the UI thread. While an action is pending,
that download’s controls are disabled. The panel refreshes the server state after success
and reports failures in its status area.

## Library Assessment

[Ketch](https://klibs.io/project/linroid/Ketch) provides a maintained Kotlin Multiplatform/JVM
download engine with HTTP(S), FTP(S), pause/resume, and persisted task support under Apache-2.0.
Its current release is still pre-1.0. It does not include SFTP or SCP, and adopting it would
still require custom SSH sources and an adapter for the server-owned workspace destination,
registration, and conversation lifecycle. Keep the existing protocol adapters and workspace
registration flow; do not add Ketch for this capability.

## Tool Calls

- `workspace:download` with `source`, and optional `directory` and `filename`.

## Code Entry Points

- `de.heckenmann.danny.agent.tools.WorkspaceDownloadTool`
- `de.heckenmann.danny.workspace.WorkspaceDownloadService`
- `de.heckenmann.danny.workspace.WorkspaceDownloadEventBus`
- `de.heckenmann.danny.workspace.WorkspaceDownloadNotificationService`
- `de.heckenmann.danny.workspace.WorkspaceDownloadTransport`
- `de.heckenmann.danny.workspace.WorkspaceFileService.registerDownloadedFile`

## Acceptance Criteria

- HTTP(S), FTP, SFTP, and SCP transfers use server-owned protocol clients.
- Active transfers expose progress and pause/resume/cancel controls to the file browser.
- Finalizing transfers remain visible while the server validates and registers the completed file.
- Failed transfers remain visible, can be retried without resubmitting the remote source, and can be dismissed.
- Start, pause, resume, cancel, failure, and completion transitions appear as conversation notifications.
- Completion notifications are included in the main-agent conversation context.
- Repeated lifecycle notifications are coalesced before entering provider context;
  actionable failures remain available.
- The default destination is `workspace/downloads`.
- Path traversal, symlink escapes, credentials, private targets, and partial files are prevented.
- Downloads are not rejected because of their size; available disk space remains the practical limit.
- When the remote transfer supplies a size, the server checks available workspace space before receiving the file contents.
- The result contains only managed workspace metadata and no credentials or raw remote error details.
