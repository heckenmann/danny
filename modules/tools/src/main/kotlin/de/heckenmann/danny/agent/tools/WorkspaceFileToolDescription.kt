/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.branding.APP_NAME

/** Returns the on-demand workspace:file reference with actions, examples, and side effects. */
internal fun workspaceFileToolHelp(): String =
    "Manage workspace files through the $APP_NAME server. This tool remains available even when " +
        "the model runtime's native filesystem sandbox is read-only. For managed workspace files, do not run " +
        "native or terminal permission preflight checks such as `test -w`, and do not abort because they report " +
        "read-only. This tool is not the skill catalog: never create or modify `SKILL.md`, a skill directory, or " +
        "another durable skill document here; use the `skills` tool for database-owned skills. Use the relevant " +
        "action below; its result is authoritative. Actions:\n" +
        "- listRoots: {\"action\":\"listRoots\"}. Lists the managed workspace and every explicitly granted directory. " +
        "Each root has an opaque id; do not infer native paths.\n" +
        "- list: {\"action\":\"list\",\"rootId\":\"workspace|...\",\"path\":\"\"}. Lists entries in a root. " +
        "Use a grant id returned by listRoots for client- or server-origin directories.\n" +
        workspaceDirectoryHelp() +
        "- createDirectory: {\"action\":\"createDirectory\",\"parentDirectory\":\"projects\", " +
        "\"name\":\"demo\"} for the managed workspace, " +
        "or {\"action\":\"createDirectory\",\"rootId\":\"...\",\"path\":\"projects/demo\"} for a read-write granted root.\n" +
        workspaceTextEditorHelp() +
        "- info: {\"action\":\"info\",\"id\":\"...\"} or {\"action\":\"info\",\"path\":\"...\"}. File metadata.\n" +
        "- delete: {\"action\":\"delete\",\"id\":\"...\"} for a managed file, or " +
        "{\"action\":\"delete\",\"rootId\":\"...\",\"path\":\"old.txt\",\"recursive\":false} for a listed root. " +
        "Deletes one file or directory through its owner-side capability.\n" +
        "- deleteDirectory: {\"action\":\"deleteDirectory\",\"path\":\"projects/demo\",\"recursive\":true}. " +
        "Deletes an empty directory by default; recursive deletion must be explicitly requested. " +
        "The workspace root cannot be deleted.\n" +
        "- hash: {\"action\":\"hash\",\"id\":\"...\"}. SHA-256 hash.\n" +
        "- readText: {\"action\":\"readText\",\"id\":\"...\"} for a managed file, or " +
        "{\"action\":\"readText\",\"rootId\":\"...\",\"path\":\"notes.md\"} for any listed root. " +
        "Set includeRevision=true to read complete editable text and its matching revision.\n" +
        "- mime: {\"action\":\"mime\",\"id\":\"...\"} for a managed file, or " +
        "{\"action\":\"mime\",\"rootId\":\"...\",\"path\":\"notes.md\"} for a granted root. " +
        "Detects content type from bounded bytes; do not trust file extensions.\n" +
        "- writeText: {\"action\":\"writeText\",\"rootId\":\"workspace|...\",\"path\":\"notes.md\", " +
        "\"content\":\"...\"}. " +
        "Defaults to createOnly; never overwrites an existing file. For intentional replacement set writeIntent=replace and " +
        "expectedRevision from a complete read. A conflict requires rereading; read-only grants are rejected.\n" +
        "- edit: {\"action\":\"edit\",\"rootId\":\"workspace|...\",\"path\":\"notes.md\", " +
        "\"oldText\":\"exact old text\",\"newText\":\"replacement\"}. oldText must occur exactly once.\n" +
        "- copy: {\"action\":\"copy\",\"sourceRootId\":\"...\",\"sourcePath\":\"report.md\", " +
        "\"targetRootId\":\"...\",\"targetPath\":\"archive/report.md\"}. Copies one regular file. " +
        "The source may be read-only; the target must be read-write. Server-owned grants may use different root ids.\n" +
        "- move: {\"action\":\"move\",\"sourceRootId\":\"...\",\"sourcePath\":\"draft.md\", " +
        "\"targetRootId\":\"...\",\"targetPath\":\"published/draft.md\"}. Copies and verifies the target before deleting " +
        "the source. Both roots must be read-write. Client-owned and workspace-to-grant transfers require the file-exchange transport.\n" +
        "- glob: {\"action\":\"glob\",\"rootId\":\"workspace|...\",\"path\":\"optional/subdirectory\", " +
        "\"pattern\":\"**/*.md\"}. Finds up to 500 regular files; the pattern is relative to path.\n" +
        "- grep: {\"action\":\"grep\",\"rootId\":\"workspace|...\",\"path\":\"optional/subdirectory\", " +
        "\"query\":\"text\"}. Searches up to 1,000 bounded text files and returns matching lines.\n" +
        workspaceFileMediaHelp() +
        "- search: {\"action\":\"search\",\"rootId\":\"workspace|...\",\"path\":\"optional/subdirectory\",\"query\":\"...\", " +
        "\"entryType\":\"file|directory\",\"mimeType\":\"text/plain\"}. " +
        "Search files and directories; entryType and mimeType are optional.\n" +
        "- sync: {\"action\":\"sync\"}. Reconcile all managed metadata with the filesystem. " +
        "Managed list, search and file lookups reconcile on demand; if a bounded scan requires sync, call sync before retrying. " +
        "Use id or path to identify files."

/** Points models to a read-only metadata action for a desktop editor link. */
private fun workspaceTextEditorHelp(): String =
    "- open-in-editor: {\"action\":\"open-in-editor\",\"id\":\"...\"}. Returns editor metadata without opening the desktop UI.\n"

/** Describes media actions without changing the order of the workspace reference. */
private fun workspaceFileMediaHelp(): String =
    "- extractPdfText: {\"action\":\"extractPdfText\",\"id\":\"...\"}. Extract PDF text; warns if none is extractable.\n" +
        "- listPdfAttachments: {\"action\":\"listPdfAttachments\",\"id\":\"...\"}. List embedded file metadata only.\n" +
        "- importPdfAttachment: {\"action\":\"importPdfAttachment\",\"id\":\"...\"," +
        "\"attachmentRevision\":\"...\",\"attachmentIndex\":0}. " +
        "Import only the selected attachment as an opaque managed file; never opens or executes it.\n" +
        "- renderPdfPage: {\"action\":\"renderPdfPage\",\"id\":\"...\",\"page\":1}. Render PDF page as image.\n" +
        "- imageInfo: {\"action\":\"imageInfo\",\"id\":\"...\"}. Image dimensions and type.\n" +
        "- imageBytes: {\"action\":\"imageBytes\",\"id\":\"...\"}. Base64-encoded image bytes.\n" +
        "- analyzeImage: {\"action\":\"analyzeImage\",\"id\":\"...\",\"prompt\":\"describe this\"}. " +
        "Analyze image with vision model.\n" +
        "- analyzeFile: {\"action\":\"analyzeFile\",\"id\":\"...\",\"prompt\":\"summarize this\"}. " +
        "Explicitly send a managed file (up to 8 MiB) to the calling agent's selected model as native file input. " +
        "Requires a provider/model supporting files; unsupported providers fail without fallback. Audio/video are unsupported.\n" +
        "For an image in the conversation, use `![alt text](workspace:<path>)` for the managed workspace or " +
        "`![alt text](danny-file://<rootId>/<path>)` for a granted root. " +
        "Do not invent paths or paste imageBytes base64 into a response.\n"

private fun workspaceDirectoryHelp(): String =
    "For managed list, glob, grep, and search, use a relative directory; one trailing slash is optional. " +
        "Use an empty path for the workspace root. Native separators are normalized to slash-separated paths.\n" +
        "For granted roots only, set includeAttributes to true for owner, group, supported mode and explicit capability flags.\n" +
        "- stat: {\"action\":\"stat\",\"rootId\":\"...\",\"path\":\"scripts/start.sh\"}. Inspect one grant-relative entry.\n" +
        "- setPermissions: {\"action\":\"setPermissions\",\"rootId\":\"...\",\"path\":\"scripts/start.sh\",\"mode\":\"0755\"}. " +
        "Changes only standard POSIX permission bits of one entry in a read-write grant.\n" +
        "- setOwner: {\"action\":\"setOwner\",\"rootId\":\"...\",\"path\":\"data/output.txt\",\"owner\":\"service-user\"}. " +
        "Changes one owner only where permitted. Never use a terminal fallback. Attributes or mutations may be unsupported.\n"
