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
5. Search visits a bounded number of regular files and returns bounded relative-path matches.
6. Missing, revoked, unreadable, disconnected-client, and unavailable grants fail closed.

## Desktop listing

In Directory Access, the user selects **Browse files** for an available grant. The list is read-only and shows only the current grant-relative folder. Opening a subdirectory or selecting **Up** changes the current folder. A filesystem notification refreshes only the visible listing if the affected path is relevant; overflow reloads the visible folder for that grant. **Refresh** explicitly reloads the same folder, including if live updates are unavailable. Closing the listing cancels the subscription. Directory notifications do not use model tools or start an agent. If live updates are interrupted, the watcher requests reconciliation and emits a rate-limited generic diagnostic without grant paths or file contents.

## Internal consumers

An explicitly configured internal index consumer can subscribe with the same grant-scoped event source; create/modify/delete supply normalized relative paths, and overflow requests an authoritative reconciliation. The subscription retains its exact authorized generation and does not invoke a model. Implementing the semantic workspace index itself remains separate (#363).

## Result

The model can query only the authorized grant-relative namespace and never learns the persisted server root automatically.
`workspace:file` provides the model-facing API for these grant-relative file operations.
A sandboxed terminal can also use a server-owned grant through the separate flow in [UC-0000021](uc_0000021_execute_terminal_tool.md).

## Tool Calls

- `workspace:file` — `listRoots`, `list`, `readText`, and `search` use opaque root IDs and relative paths.

## Code Entry Points

- `de.heckenmann.danny.ui.directories.GrantedDirectoryBrowser` (desktop read-only listing)

- `de.heckenmann.danny.agent.tools.WorkspaceFileTool`
- `de.heckenmann.danny.agent.tools.DirectoryToolPortAdapter`
- `de.heckenmann.danny.workspace.DirectoryGrantService`
