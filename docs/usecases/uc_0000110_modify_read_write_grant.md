# UC-0000110: Modify a read-write directory grant

## Goal

Allow a model to perform a narrowly defined text mutation beneath an explicitly read-write server or client grant.

## Primary Actors

- Main agent or configured sub-agent
- Application server

## Preconditions

- The user created a grant and explicitly selected **Read and write**.
- `workspace:file` is enabled for the requesting agent.

## Main Flow

1. For a new file, the model supplies an opaque grant ID, relative path, and bounded UTF-8 content to `writeText`. The default is create-only.
2. To replace a file, the model reads the complete text with `includeRevision:true` and supplies `writeIntent:"replace"` and that `expectedRevision`.
3. The server and, for client-owned roots, the registered desktop capability enforce the live grant and validate the destination before publication.
4. The owner writes new content only at an absent path, or replaces an existing regular file whose revision still matches. Neither operation overwrites a competing directory entry.
5. The operation returns the grant-relative path on success. A stale revision yields `WRITE_CONFLICT` and requires a fresh read before retrying.

## Result

The mutation is confined to the approved root and does not grant terminal, JavaScript, canvas, provider, or arbitrary JVM filesystem access.

## Tool Calls

- `workspace:file` — `writeText` is available only for a currently authorized `READ_WRITE` root.

## Code Entry Points

- `de.heckenmann.danny.agent.tools.WorkspaceFileTool`
- `de.heckenmann.danny.workspace.DirectoryGrantService`

## Acceptance Criteria

- `READ_ONLY` returns `ACCESS_DENIED: directory is read-only`.
- Authorization is reloaded immediately before writing.
- Content and search/list responses are bounded.
- The `writeText` action enforces its own grant authorization. Sandboxed terminal access follows the separate consent and server-grant rules in [UC-0000021](uc_0000021_execute_terminal_tool.md).
- A capability without conditional publication support fails closed; it does not fall back to an unconditional write.
- Atomic no-clobber publication requires filesystem support. The scoped, optimistic operation does not lock arbitrary external processes or their already-open file handles.
