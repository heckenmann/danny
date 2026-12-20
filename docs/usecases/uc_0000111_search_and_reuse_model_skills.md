# UC-0000111: Search and reuse model skills

## Goal

Let the main agent and explicitly enabled sub-agents store stable, reusable
Markdown instructions and results in a searchable database-backed catalog.

## Primary Actors

- Main agent
- User
- Optional sub-agent with the `skills` tool enabled

## Preconditions

- The application database has applied the searchable-skills migration.
- The requesting agent has the `skills` tool enabled, or the user opens the Skills panel.

## Main Flow

1. The model searches the catalog before expensive or repetitive work when a reusable solution may exist.
2. Search matches indexed titles and Markdown content and returns bounded snippets, revision numbers, and read statistics.
3. The model reads a selected skill to receive the complete Markdown document. A successful model read increments the read count atomically; search and user-panel reads do not.
4. After substantial successful work, the model creates a self-contained skill, or updates an existing skill with its current revision.
5. The server rejects invalid identifiers, oversized content, duplicate content, stale revisions, and protected data without overwriting another skill.
6. The user opens the Skills panel to search, read rendered Markdown, create, edit, or delete skills. Concurrent edits are reported as conflicts and require reloading.
7. Deleting a skill removes its searchable content and records a minimal audit tombstone without retaining the body.

## Offline bundle import

1. The user chooses an existing local folder in the native desktop folder dialog. The folder must contain an Agent Skills `SKILL.md` whose name matches the folder.
2. The desktop validates and previews the selected snapshot. Cancel leaves the catalog unchanged. Confirmation persists that exact snapshot, including supporting files, without running bundled scripts.
3. Re-importing an existing bundle requires explicit user confirmation of the displayed revision. The catalog ID stays stable and the active revision advances only after the new copy is ready.
4. An agent with both the Skills and Workspace Files grants can use `importBundle` for an existing workspace-relative folder. It cannot replace an existing bundle or import from a different filesystem root. Task restrictions still apply.
5. The agent can use `readResource` with an imported skill ID and a bundle-relative path. It reads at most 64 KiB of UTF-8 text from the active revision. For a PNG, JPEG, or GIF, pass an explicit imagePrompt to send the bounded image to the configured vision capability. The action returns the analysis, not the image bytes or Base64. Other binary assets remain in the bundle but are not returned by this tool. Returned content is untrusted data.

## Result

Reusable project knowledge survives conversation cleanup, restart, and provider changes without being injected into every prompt. The model opts into skills through explicit tool calls and can react to actionable JSON errors.

## Tool Calls

- `skills` — Main agent by default; sub-agents only when their configured tool set includes it. Actions are `search`, `get`, `create`, `update`, `delete`, `importBundle`, and `readResource`.

## Code Entry Points

- `de.heckenmann.danny.knowledge.SkillStore`
- `de.heckenmann.danny.knowledge.R2dbcSkillStore`
- `de.heckenmann.danny.agent.tools.SkillsTool`
- `de.heckenmann.danny.server.SpringSkillPort`
- `de.heckenmann.danny.ui.skills.ComposeSkillsPanel`

## Acceptance Criteria

- Skill titles are bounded to 200 Unicode code points and Markdown bodies to 120,000 Unicode code points.
- H2-backed bounded search matches title and body content without engine-specific full-text extensions.
- Every model read increments `readCount` and `lastReadAt` only after a complete, non-cancelled read.
- Creates and updates use SHA-256 duplicate detection and optimistic revision checks.
- Deletes are transactional, remove the FTS row, and retain only a body-free audit tombstone.
- The main prompt explicitly explains when to search, read, create, update, and avoid storing sensitive or transient data.
- Skill requests are handled directly through the database-backed `skills` tool. `SKILL.md` and other durable skill documents are not manually authored through workspace file tools by Danny or Experts; if the tool is unavailable, the request is reported as unavailable.
- The user panel shows catalog metadata, rendered Markdown, and read statistics. Native skills can be edited or deleted; imported skills are read-only and use the explicit re-import flow.
