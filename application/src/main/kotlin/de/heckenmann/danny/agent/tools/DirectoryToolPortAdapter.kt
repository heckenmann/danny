/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ToolDirectoryAttributes
import de.heckenmann.danny.agent.tools.api.ToolDirectoryEntry
import de.heckenmann.danny.agent.tools.api.ToolDirectoryGrant
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMatch
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMimeType
import de.heckenmann.danny.agent.tools.api.ToolEditableText
import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent
import de.heckenmann.danny.protocol.DirectoryFileAttributes
import de.heckenmann.danny.protocol.FileReference
import de.heckenmann.danny.workspace.DirectoryGrantAttributeOperations
import de.heckenmann.danny.workspace.DirectoryGrantService
import de.heckenmann.danny.workspace.UnifiedFileService
import de.heckenmann.danny.workspace.WorkspaceMimeTypeDetector
import de.heckenmann.danny.workspace.readEditableText
import org.springframework.stereotype.Component

/** Server-owned adapter between the model tool and directory authorization service. */
@Component
class DirectoryToolPortAdapter(
    private val grants: DirectoryGrantService,
    private val files: UnifiedFileService,
    private val mimeDetector: WorkspaceMimeTypeDetector,
) : DirectoryToolPort {
    private val attributes = DirectoryGrantAttributeOperations(grants)

    override fun listGrants(): List<ToolDirectoryGrant> =
        grants.listGrants().map { ToolDirectoryGrant(it.id, it.displayName, it.origin.name, it.mode.name, grants.isAvailable(it)) }

    override fun list(
        grantId: String,
        path: String,
    ): List<ToolDirectoryEntry> = files.list(FileReference(grantId, path)).map { ToolDirectoryEntry(it.path, it.directory, it.sizeBytes) }

    override fun stat(
        grantId: String,
        path: String,
    ): ToolDirectoryAttributes = attributes.stat(grantId, path).toToolAttributes()

    override fun listAttributes(
        grantId: String,
        path: String,
    ): List<ToolDirectoryAttributes> = attributes.list(grantId, path).map { it.toToolAttributes() }

    override fun setPermissions(
        grantId: String,
        path: String,
        mode: String,
    ): ToolDirectoryAttributes = attributes.setPermissions(grantId, path, mode).toToolAttributes()

    override fun setOwner(
        grantId: String,
        path: String,
        owner: String,
    ): ToolDirectoryAttributes = attributes.setOwner(grantId, path, owner).toToolAttributes()

    override fun readText(
        grantId: String,
        path: String,
    ): String = files.readText(FileReference(grantId, path))

    override fun detectMimeType(
        grantId: String,
        path: String,
    ): ToolDirectoryMimeType =
        files.readPrefix(FileReference(grantId, path), MAX_MIME_DETECTION_BYTES).let { bytes ->
            ToolDirectoryMimeType(mimeDetector.detect(bytes), bytes.size)
        }

    override fun search(
        grantId: String,
        query: String,
        path: String,
    ): List<ToolDirectoryMatch> = grants.search(grantId, query, path).map { ToolDirectoryMatch(it.path, it.line, it.snippet) }

    override fun glob(
        grantId: String,
        path: String,
        pattern: String,
    ): List<ToolDirectoryEntry> = grants.glob(grantId, path, pattern).map { ToolDirectoryEntry(it.path, it.directory, it.sizeBytes) }

    override fun readEditableText(
        grantId: String,
        path: String,
    ): ToolEditableText =
        grants.openFileRead(grantId, path).use {
            val snapshot = it.readEditableText(MAX_TOOL_EDITABLE_TEXT_BYTES)
            ToolEditableText(snapshot.text, snapshot.sha256)
        }

    override fun publishText(
        grantId: String,
        path: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): String = grants.publishText(grantId, path, content, intent.toProtocolIntent())

    override fun writeText(
        grantId: String,
        path: String,
        content: String,
    ): String = files.writeText(FileReference(grantId, path), content)

    override fun editText(
        grantId: String,
        path: String,
        oldText: String,
        newText: String,
    ): String = grants.editText(grantId, path, oldText, newText)

    override fun createDirectory(
        grantId: String,
        path: String,
    ): String = grants.createDirectory(grantId, path)

    override fun delete(
        grantId: String,
        path: String,
        recursive: Boolean,
    ) = files.delete(FileReference(grantId, path), recursive)

    override fun copy(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String = grants.copy(sourceGrantId, sourcePath, targetGrantId, targetPath)

    override fun move(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String = grants.move(sourceGrantId, sourcePath, targetGrantId, targetPath)

    private fun DirectoryFileAttributes.toToolAttributes() =
        ToolDirectoryAttributes(path, directory, sizeBytes, owner, group, mode, permissions, ownerSupported, posixPermissionsSupported)

    private companion object {
        const val MAX_MIME_DETECTION_BYTES = 1024 * 1024
    }
}
