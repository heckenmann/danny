/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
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
    ): String {
        val plan = WorkspaceFileDirectories.planTransfer(workspaceRoot(), sourcePath, destinationDirectory, requestedName)
        val dataRoot = requireNotNull(plan.root.parent)
        require(Files.getFileStore(dataRoot) == Files.getFileStore(plan.target.parent)) { "Workspace copy requires local staging" }
        val staging = Files.createTempDirectory(dataRoot, ".danny-folder-copy-")
        val created = mutableListOf(staging)
        try {
            val payload = staging.resolve("payload")
            val copies = stageCopies(plan, payload, created)
            checkLocalCopyCancellation()
            val parent = WorkspaceFileDirectories.existing(destinationDirectory, plan.root, asSource = false)
            require(parent == plan.target.parent) { "Workspace destination changed" }
            publishCopies(plan, payload, copies)
        } finally {
            created.asReversed().forEach(Files::deleteIfExists)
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
                Files.move(plan.target, payload)
            } catch (rollbackFailure: Exception) {
                if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
    }
}
