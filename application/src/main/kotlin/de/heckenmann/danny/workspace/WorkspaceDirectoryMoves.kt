/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileStore
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/** Relocates an authorized directory and restores its original location if metadata cannot be committed. */
internal class WorkspaceDirectoryMoves(
    private val store: WorkspaceFileStore,
    private val workspaceRoot: () -> Path,
) {
    fun move(
        sourcePath: String,
        destinationDirectory: String,
        requestedName: String?,
    ): String {
        val plan = WorkspaceFileDirectories.planTransfer(workspaceRoot(), sourcePath, destinationDirectory, requestedName)
        require(Files.getFileStore(plan.source) == Files.getFileStore(plan.target.parent)) {
            "The workspace directory cannot be moved across filesystems"
        }
        val destination = plan.root.relativize(plan.target).joinToString("/")
        val normalizedSource = plan.root.relativize(plan.source).joinToString("/")
        val now = Instant.now()
        val updates =
            store.listWorkspaceFiles().mapNotNull { before ->
                val path = WorkspaceFilePaths.normalizeRelativePath(before.relativePath)
                if (!path.startsWith("$normalizedSource/")) return@mapNotNull null
                if (readDirectWorkspaceAttributes(plan.root, path, rejectInvalid = true) == null) return@mapNotNull null
                before to before.copy(relativePath = destination + path.removePrefix(normalizedSource), updatedAt = now)
            }
        checkLocalCopyCancellation()
        try {
            Files.move(plan.source, plan.target)
        } catch (_: FileAlreadyExistsException) {
            throw WorkspaceDestinationConflict(destination)
        }
        try {
            store.relocateWorkspaceFiles(updates)
        } catch (failure: Exception) {
            try {
                Files.move(plan.target, plan.source)
            } catch (rollbackFailure: Exception) {
                if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
        return destination
    }
}
