/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import java.io.IOException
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
        expectedDestination: WorkspaceDirectoryReplacementRevision? = null,
    ): String {
        val plan =
            WorkspaceFileDirectories.planTransfer(
                workspaceRoot(),
                sourcePath,
                destinationDirectory,
                requestedName,
                expectedDestination,
            )
        require(Files.getFileStore(plan.source) == Files.getFileStore(plan.target.parent)) {
            "The workspace directory cannot be moved across filesystems"
        }
        val destination = plan.root.relativize(plan.target).joinToString("/")
        val normalizedSource = plan.root.relativize(plan.source).joinToString("/")
        if (expectedDestination != null) return replace(plan, destination, normalizedSource, expectedDestination)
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

    private fun replace(
        plan: WorkspaceDirectoryTransferPlan,
        destination: String,
        normalizedSource: String,
        expected: WorkspaceDirectoryReplacementRevision,
    ): String {
        val dataRoot = requireNotNull(plan.root.parent)
        require(Files.getFileStore(plan.source) == Files.getFileStore(dataRoot)) { "Workspace replacement requires local staging" }
        val staging = Files.createTempDirectory(dataRoot, ".danny-folder-replace-")
        val backup = staging.resolve("original")
        val sourceRevision = WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.source)
        val displaced = store.listWorkspaceFiles().filter { it.relativePath.startsWith("$destination/") }
        val now = Instant.now()
        val relocations = directoryRelocations(plan, normalizedSource, destination, now)
        try {
            replaceTarget(plan, destination, expected, sourceRevision, backup, displaced, relocations)
        } finally {
            try {
                Files.deleteIfExists(staging)
            } catch (_: IOException) {
                // Keep a displaced tree if rollback could not restore it.
            }
        }
        return destination
    }

    private fun directoryRelocations(
        plan: WorkspaceDirectoryTransferPlan,
        normalizedSource: String,
        destination: String,
        now: Instant,
    ) = store.listWorkspaceFiles().mapNotNull { before ->
        val path = WorkspaceFilePaths.normalizeRelativePath(before.relativePath)
        if (!path.startsWith("$normalizedSource/")) return@mapNotNull null
        if (readDirectWorkspaceAttributes(plan.root, path, rejectInvalid = true) == null) return@mapNotNull null
        before to before.copy(relativePath = destination + path.removePrefix(normalizedSource), updatedAt = now)
    }

    private fun replaceTarget(
        plan: WorkspaceDirectoryTransferPlan,
        destination: String,
        expected: WorkspaceDirectoryReplacementRevision,
        sourceRevision: WorkspaceDirectoryReplacementRevision,
        backup: Path,
        displaced: List<WorkspaceFileRecord>,
        relocations: List<Pair<WorkspaceFileRecord, WorkspaceFileRecord>>,
    ) {
        if (WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.target) != expected) {
            throw WorkspaceDestinationConflict(
                destination,
                directoryReplacement = WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.target),
            )
        }
        Files.move(plan.target, backup, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        var sourceMoved = false
        try {
            verifyBackup(backup, expected)
            check(WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.source) == sourceRevision) {
                "Workspace source changed during replacement"
            }
            Files.move(plan.source, plan.target, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            sourceMoved = true
            check(WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.target).sha256 == sourceRevision.sha256) {
                "Workspace source changed during replacement"
            }
            store.replaceWorkspaceDirectoryFiles(displaced, relocations, emptyList())
        } catch (failure: Exception) {
            restoreReplacement(plan, destination, backup, sourceMoved, failure)
        }
        try {
            deleteTree(backup)
        } catch (_: Exception) {
            // Metadata and the replacement are committed; leave the old tree for recovery.
        }
    }

    private fun verifyBackup(
        backup: Path,
        expected: WorkspaceDirectoryReplacementRevision,
    ) {
        val actual = WorkspaceDirectoryReplacementRevisionReader.read(backup.parent, backup)
        if (actual.sha256 != expected.sha256) throw WorkspaceDestinationConflict(expected.relativePath)
    }

    private fun restoreReplacement(
        plan: WorkspaceDirectoryTransferPlan,
        destination: String,
        backup: Path,
        sourceMoved: Boolean,
        failure: Exception,
    ): Nothing {
        try {
            if (sourceMoved) Files.move(plan.target, plan.source)
            Files.move(backup, plan.target)
        } catch (recoveryFailure: Exception) {
            if (recoveryFailure !== failure) failure.addSuppressed(recoveryFailure)
            throw IllegalStateException("Workspace directory replacement failed; the original is retained for recovery", failure)
        }
        if (failure is WorkspaceDestinationConflict) {
            throw WorkspaceDestinationConflict(
                destination,
                directoryReplacement = WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.target),
            )
        }
        throw failure
    }

    private fun deleteTree(path: Path) {
        Files.walk(path).use { entries -> entries.sorted(java.util.Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }
}
