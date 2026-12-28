/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption

/** Moves a managed directory on its current filesystem without changing the IDs of its files. */
internal fun WorkspaceFileService.moveSelectedDirectory(
    source: String,
    destination: String,
    requestedName: String?,
    expectedDestination: WorkspaceDirectoryReplacementRevision? = null,
): String =
    syncOperations.managedTransfer {
        folderMoves.move(source, destination, requestedName, expectedDestination).also {
            recordActivity("Workspace folder moved: $source to $it.", it, "move-directory")
        }
    }

/** Copies a managed folder into a fresh destination and assigns new identities to its files. */
internal fun WorkspaceFileService.copySelectedDirectory(
    source: String,
    destination: String,
    requestedName: String?,
    expectedDestination: WorkspaceDirectoryReplacementRevision? = null,
): String =
    syncOperations.managedTransfer {
        folderCopies.copy(source, destination, requestedName, expectedDestination).also {
            recordActivity("Workspace folder copied: $source to $it.", it, "copy-directory")
        }
    }

/** Transfers a selected file into an existing managed directory. */
internal fun WorkspaceFileService.transferSelectedFile(
    id: String,
    destinationDirectory: String,
    move: Boolean,
    requestedName: String? = null,
    expectedDestination: WorkspaceReplacementRevision? = null,
): WorkspaceFileRecord =
    syncOperations.managedTransfer {
        val source = requireFileWithoutContent(id, null)
        val root = workspaceRoot().toRealPath()
        val directory = WorkspaceFileDirectories.existing(destinationDirectory, root, asSource = false)
        val name = requestedName ?: source.relativePath.substringAfterLast('/')
        require(name.isNotBlank() && name == name.trim() && name != "." && name != "..") { "Invalid workspace entry name" }
        require(name.none { it in "/\\:" || it.isISOControl() }) { "Invalid workspace entry name" }
        val destination = directory.resolve(name)
        WorkspaceFilePaths.requireUnmanagedSkillPath(destination, root)
        val target = root.relativize(destination).joinToString("/")
        if (expectedDestination != null) {
            return@managedTransfer replaceWorkspaceFile(source, target, expectedDestination, move)
        }

        fun occupied(): WorkspaceDestinationConflict =
            WorkspaceDestinationConflict(target, if (source.relativePath == target) null else workspaceReplacementRevision(target))
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) throw occupied()
        try {
            if (move) transferOperations.move(source.relativePath, target) else transferOperations.copy(source.relativePath, target)
        } catch (_: FileAlreadyExistsException) {
            throw occupied()
        }
    }
