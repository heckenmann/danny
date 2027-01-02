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
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

/** Copies bounded authorized directory trees privately, then publishes the new directory and file records. */
internal class WorkspaceDirectoryCopies(
    private val store: WorkspaceFileStore,
    private val workspaceRoot: () -> Path,
    private val mimeDetector: WorkspaceMimeTypeDetector,
) {
    fun copy(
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
        val dataRoot = requireNotNull(plan.root.parent)
        require(Files.getFileStore(dataRoot) == Files.getFileStore(plan.target.parent)) { "Workspace copy requires local staging" }
        val staging = Files.createTempDirectory(dataRoot, ".danny-folder-copy-")
        val created = mutableListOf(staging)
        try {
            val sourceRevision =
                if (expectedDestination ==
                    null
                ) {
                    null
                } else {
                    WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.source)
                }
            val payload = staging.resolve("payload")
            val copies = stageCopies(plan, payload, created)
            checkLocalCopyCancellation()
            if (sourceRevision != null) {
                check(WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.source) == sourceRevision) {
                    "Workspace source changed during replacement"
                }
            }
            val parent = WorkspaceFileDirectories.existing(destinationDirectory, plan.root, asSource = false)
            require(parent == plan.target.parent) { "Workspace destination changed" }
            val rollback = WorkspaceCopyRollback(plan, payload, copies)
            if (expectedDestination == null) {
                publishCopies(plan, payload, copies, rollback)
            } else {
                publishReplacement(plan, payload, copies, expectedDestination, requireNotNull(sourceRevision), rollback)
            }
        } finally {
            created.asReversed().forEach { path ->
                try {
                    Files.deleteIfExists(path)
                } catch (_: IOException) {
                    // A failed rollback keeps its original tree available for recovery.
                }
            }
        }
        return plan.root.relativize(plan.target).joinToString("/")
    }

    private fun stageCopies(
        plan: WorkspaceDirectoryTransferPlan,
        payload: Path,
        created: MutableList<Path>,
    ): List<WorkspaceFileRecord> =
        buildList {
            for (source in plan.entries) {
                checkLocalCopyCancellation()
                val relative = plan.source.relativize(source)
                val entry = payload.resolve(relative)
                require(source.toRealPath() == source) { "Workspace source changed" }
                if (Files.isDirectory(source, NOFOLLOW_LINKS)) {
                    created.add(Files.createDirectory(entry))
                } else {
                    add(stageFile(plan, source, entry, relative))
                    created.add(entry)
                }
            }
        }

    private fun stageFile(
        plan: WorkspaceDirectoryTransferPlan,
        source: Path,
        entry: Path,
        relative: Path,
    ): WorkspaceFileRecord {
        val sourceRelative = plan.root.relativize(source).joinToString("/")
        val destinationRelative = plan.root.relativize(plan.target.resolve(relative)).joinToString("/")
        return copyLocalFileStaged(
            resolveSource = {
                WorkspaceFilePaths.resolveManagedPath(sourceRelative, plan.root).also {
                    require(it == source) { "Workspace source changed" }
                }
            },
            resolveTarget = { entry },
        ) { published, size, digest ->
            val now = Instant.now()
            WorkspaceFileRecord(
                id = UUID.randomUUID().toString(),
                relativePath = destinationRelative,
                originalName = source.fileName.toString(),
                mimeType = mimeDetector.detect(published),
                sizeBytes = size,
                sha256 = HexFormat.of().formatHex(digest),
                extractedText = null,
                importedAt = now,
                updatedAt = now,
            )
        }
    }

    private fun publishCopies(
        plan: WorkspaceDirectoryTransferPlan,
        payload: Path,
        copies: List<WorkspaceFileRecord>,
        rollback: WorkspaceCopyRollback,
    ) {
        try {
            Files.move(payload, plan.target)
        } catch (_: FileAlreadyExistsException) {
            throw WorkspaceDestinationConflict(plan.root.relativize(plan.target).joinToString("/"))
        }
        try {
            store.insertWorkspaceFiles(copies)
        } catch (failure: Exception) {
            try {
                rollback.reclaim(restoringOriginal = false)
            } catch (rollbackFailure: Exception) {
                if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
    }

    private fun publishReplacement(
        plan: WorkspaceDirectoryTransferPlan,
        payload: Path,
        copies: List<WorkspaceFileRecord>,
        expected: WorkspaceDirectoryReplacementRevision,
        expectedSource: WorkspaceDirectoryReplacementRevision,
        rollback: WorkspaceCopyRollback,
    ) {
        val staging = payload.parent
        val destination = plan.root.relativize(plan.target).joinToString("/")
        check(WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.source) == expectedSource) {
            "Workspace source changed during replacement"
        }
        val current = WorkspaceDirectoryReplacementRevisionReader.read(plan.root, plan.target)
        if (current != expected) throw WorkspaceDestinationConflict(destination, directoryReplacement = current)
        val displaced = store.listWorkspaceFiles().filter { it.relativePath.startsWith("$destination/") }
        val backup = staging.resolve("original")
        Files.move(plan.target, backup, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        var published = false
        try {
            val backedUp = WorkspaceDirectoryReplacementRevisionReader.read(staging, backup)
            if (backedUp.sha256 != expected.sha256) {
                throw WorkspaceDestinationConflict(destination)
            }
            Files.move(payload, plan.target, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            published = true
            store.replaceWorkspaceDirectoryFiles(displaced, emptyList(), copies)
        } catch (failure: Exception) {
            try {
                if (published) rollback.reclaim(restoringOriginal = true)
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
        try {
            deleteTree(backup)
        } catch (_: Exception) {
            // Metadata and the replacement are already committed; leave the old tree for recovery.
        }
    }

    private fun deleteTree(path: Path) {
        Files.walk(path).use { entries -> entries.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }
}
