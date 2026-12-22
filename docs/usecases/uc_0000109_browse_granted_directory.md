# UC-0000109: Browse a granted directory

## Goal

Let an enabled model inspect only explicitly granted directory contents without receiving native host paths.

## Primary Actors

- Main agent or configured sub-agent
- Application server

## Preconditions

- A direct user action created an available directory grant.
- `workspace:file` is enabled for the requesting agent.

## Main Flow

1. The model calls `workspace:file` with `listRoots` and receives opaque root IDs, names, origins, modes, and availability only.
2. The model supplies one root ID and a relative path to list entries or read bounded UTF-8 text.
3. The server invokes the matching client capability for only the requested listing, file, or
   search. Capability registration itself does not enumerate or transfer file metadata/content.
4. The filesystem owner reloads the grant, rejects absolute paths, parent traversal, control
   characters, and symlink escapes, and canonicalizes the target.
5. The filesystem owner searches regular UTF-8 files in bounded chunks and returns short,
   grant-relative matches with line numbers. Search limits file count, results, and elapsed time,
   not the size of an individual file. An expired search reports its time budget instead of no matches.
6. Missing, revoked, unreadable, disconnected-client, and unavailable grants fail closed.

## Result

The model can query only the authorized grant-relative namespace and never learns the persisted server root automatically.
`workspace:file` provides the model-facing API for these grant-relative file operations.
A sandboxed terminal can also use a server-owned grant through the separate flow in [UC-0000021](uc_0000021_execute_terminal_tool.md).

## Tool Calls

- `workspace:file` — `listRoots`, `list`, `readText`, and `search` use opaque root IDs and relative paths.

## Code Entry Points

- `de.heckenmann.danny.agent.tools.WorkspaceFileTool`
- `de.heckenmann.danny.agent.tools.DirectoryToolPortAdapter`
- `de.heckenmann.danny.workspace.DirectoryGrantService`
