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

## Inspect and change ownership and permissions (#357)

- `stat` returns the grant-relative path, entry type, regular-file size, owner and group when
  available, nine POSIX permission characters, and the equivalent standard octal mode
  (for example `0644`). Owner and POSIX capability flags are independent.
- `list` with `includeAttributes: true` inspects bounded direct children; it skips symbolic
  links and special filesystem objects instead of following them. Ordinary listing does not
  read ownership or permission attributes.
- `setPermissions` requires a read-write grant, a regular file or directory beneath the root,
  and a four-character octal string from `0000` to `0777`. Special bits, ACLs and recursion are
  out of scope.
- `setOwner` resolves a single user through the filesystem owner's principal API. It requires a
  read-write grant and the operating system's own permission to change the owner. It does not
  change group, grant mode, or grant availability.
- Mutations return updated attributes. Unsupported attributes, unavailable safe mutation
  primitives, access denial, unknown users, missing entries, validation and I/O errors return
  categorized, path-free failures. The model must not fall back to a terminal command.
- The owner reloads the authorization before the mutation and traverses open directory handles
  without following symbolic links. On supported POSIX systems, the final file or directory is
  held open during the operation, so a replacement at the same name is never modified. Providers
  without secure descriptor-based mutation can inspect supported attributes but cannot safely
  mutate them. The grant root's attributes cannot be changed.

### Example tool calls

```json
{"action":"stat","rootId":"grant-…","path":"scripts/start.sh"}
{"action":"list","rootId":"grant-…","path":"scripts","includeAttributes":true}
{"action":"setPermissions","rootId":"grant-…","path":"scripts/start.sh","mode":"0755"}
{"action":"setOwner","rootId":"grant-…","path":"data/output.txt","owner":"service-user"}
```

All actions are available through the existing enabled `workspace:file` tool, including the
JavaScript tool bridge. Resource-scoped tasks still cannot address external grants.

### Implementation decision

Java NIO attribute views address a directory entry by name and do not bind a later mutation to
the entry checked earlier. The maintained JNR POSIX library provides descriptor-based stat,
ownership and permission operations on supported Unix systems. Its native interface is also
used to open each path component relative to an open directory without following links. This
keeps mutations bound to the inspected inode without shell commands; unsupported platforms fail
closed. JNR POSIX is available under EPL-2.0, GPL-2.0 or LGPL-2.1, and its native runtime and
transitive licenses must be included in release verification.

### Additional code entry points

- `de.heckenmann.danny.workspace.DirectoryGrantAttributeOperations`
- `de.heckenmann.danny.workspace.DirectoryEntryAttributeAccess`
- `de.heckenmann.danny.agent.tools.WorkspaceGrantedAttributeActions`
