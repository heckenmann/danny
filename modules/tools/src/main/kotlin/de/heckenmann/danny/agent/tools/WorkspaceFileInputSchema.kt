/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField

internal val workspaceFileInput = AnnotatedToolInput(WorkspaceFileInput::class.java)

@ToolInputContract
private class WorkspaceFileInput(
    @ToolInputField(
        choices = [
            "listRoots",
            "list",
            "stat",
            "setPermissions",
            "setOwner",
            "createDirectory",
            "search",
            "glob",
            "grep",
            "writeText",
            "edit",
            "copy",
            "move",
            "info",
            "open-in-editor",
            "sync",
            "delete",
            "deleteDirectory",
            "hash",
            "readText",
            "mime",
            "extractPdfText",
            "listPdfAttachments",
            "importPdfAttachment",
            "renderPdfPage",
            "imageInfo",
            "imageBytes",
            "analyzeImage",
            "analyzeFile",
        ],
        defaultValue = "list",
    )
    val action: String?,
    @ToolInputField(description = "Managed workspace or opaque grant from listRoots.")
    val rootId: String?,
    @ToolInputField(description = "Relative path under the selected root.")
    val path: String?,
    @ToolInputField(description = "Opt in to ownership and POSIX attributes for granted-directory list.", defaultValue = "false")
    val includeAttributes: Boolean?,
    @ToolInputField(description = "Standard octal permission string such as 0644 or 0755 for setPermissions.")
    val mode: String?,
    @ToolInputField(description = "Filesystem owner principal name for setOwner.")
    val owner: String?,
    @ToolInputField(
        description = "Managed file ID for managed-file actions; a relative path is usually accepted instead.",
    )
    val id: String?,
    @ToolInputField(description = "Optional managed parent for createDirectory with name.")
    val parentDirectory: String?,
    @ToolInputField(description = "Directory name for managed createDirectory.")
    val name: String?,
    @ToolInputField(description = "Required for search and grep.")
    val query: String?,
    @ToolInputField(description = "Optional search filter.", choices = ["file", "directory"])
    val entryType: String?,
    @ToolInputField(description = "Optional file-type search filter; not for directories.")
    val mimeType: String?,
    @ToolInputField(description = "Required for glob.")
    val pattern: String?,
    @ToolInputField(description = "Required for writeText.")
    val content: String?,
    @ToolInputField(
        description = "Write intent; createOnly never overwrites.",
        choices = ["createOnly", "replace"],
        defaultValue = "createOnly",
    )
    val writeIntent: String?,
    @ToolInputField(description = "Required only for replace. Use the revision from readText with includeRevision.")
    val expectedRevision: String?,
    @ToolInputField(description = "Return complete bounded text and its revision for a later conditional write.", defaultValue = "false")
    val includeRevision: Boolean?,
    @ToolInputField(description = "Required for edit; must occur exactly once.")
    val oldText: String?,
    @ToolInputField(description = "Replacement for edit; may be empty.")
    val newText: String?,
    @ToolInputField(description = "Required root for copy or move source.")
    val sourceRootId: String?,
    @ToolInputField(description = "Required copy or move source path.")
    val sourcePath: String?,
    @ToolInputField(description = "Required root for copy or move target.")
    val targetRootId: String?,
    @ToolInputField(description = "Required copy or move destination path.")
    val targetPath: String?,
    @ToolInputField(description = "Explicitly enable recursive deletion.", defaultValue = "false")
    val recursive: Boolean?,
    @ToolInputField(description = "One-based page for renderPdfPage.", defaultValue = "1")
    val page: Int?,
    @ToolInputField(description = "Zero-based index from listPdfAttachments; required for importPdfAttachment.")
    val attachmentIndex: Int?,
    @ToolInputField(description = "PDF content revision returned by listPdfAttachments; required for importPdfAttachment.")
    val attachmentRevision: String?,
    @ToolInputField(description = "Required for analyzeFile and analyzeImage.")
    val prompt: String?,
)
