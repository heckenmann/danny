/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.DirectoryToolPort
import de.heckenmann.danny.agent.tools.api.ToolDirectoryEntry
import de.heckenmann.danny.agent.tools.api.ToolDirectoryGrant
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMatch
import de.heckenmann.danny.agent.tools.api.ToolDirectoryMimeType
import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent

internal class FakeDirectoryToolPort : DirectoryToolPort {
    var copyRequest: Transfer? = null
    var moveRequest: Transfer? = null

    override fun listGrants(): List<ToolDirectoryGrant> =
        listOf(ToolDirectoryGrant("grant-client", "Client documents", "CLIENT", "READ_WRITE", available = true))

    override fun list(
        grantId: String,
        path: String,
    ): List<ToolDirectoryEntry> = listOf(ToolDirectoryEntry("notes.txt", directory = false, sizeBytes = 14))

    override fun readText(
        grantId: String,
        path: String,
    ): String = "client content"

    override fun detectMimeType(
        grantId: String,
        path: String,
    ): ToolDirectoryMimeType = ToolDirectoryMimeType("text/plain", 14)

    override fun search(
        grantId: String,
        query: String,
        path: String,
    ): List<ToolDirectoryMatch> = emptyList()

    override fun glob(
        grantId: String,
        path: String,
        pattern: String,
    ): List<ToolDirectoryEntry> = emptyList()

    override fun publishText(
        grantId: String,
        path: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): String = path

    override fun writeText(
        grantId: String,
        path: String,
        content: String,
    ): String = path

    override fun editText(
        grantId: String,
        path: String,
        oldText: String,
        newText: String,
    ): String = path

    override fun createDirectory(
        grantId: String,
        path: String,
    ): String = path

    override fun delete(
        grantId: String,
        path: String,
        recursive: Boolean,
    ) = Unit

    override fun copy(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String = targetPath.also { copyRequest = Transfer(sourceGrantId, sourcePath, targetGrantId, targetPath) }

    override fun move(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String = targetPath.also { moveRequest = Transfer(sourceGrantId, sourcePath, targetGrantId, targetPath) }
}

/**
 * The source and destination grants and paths for a file-transfer test.
 */
internal data class Transfer(
    /** Identifier of the source directory grant. */
    val sourceRootId: String,
    /** Grant-relative path copied from the source directory. */
    val sourcePath: String,
    /** Identifier of the destination directory grant. */
    val targetRootId: String,
    /** Grant-relative path written under the destination directory. */
    val targetPath: String,
)
