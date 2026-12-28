/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import java.util.HexFormat

/** Offers replacement only for a managed destination with verified current contents. */
internal fun WorkspaceFileService.workspaceReplacementRevision(path: String): WorkspaceReplacementRevision? =
    workspaceReplacementRecord(path)?.let { record ->
        WorkspaceReplacementRevision(record.id, record.updatedAt.toString(), requireNotNull(record.sha256))
    }

private fun WorkspaceFileService.workspaceReplacementRecord(path: String): WorkspaceFileRecord? {
    val record = store.getWorkspaceFileByPath(path) ?: return null
    if (record.sha256 == null) return null
    val root = workspaceRoot().toRealPath()
    val destination = replacementTarget(path, root)
    return record.takeIf {
        Files.isRegularFile(destination, NOFOLLOW_LINKS) &&
            WorkspaceFilePaths.sha256(destination, cancellable = true, noFollowLinks = true) == record.sha256
    }
}

/** Publishes a staged file only if the confirmed destination still matches. */
internal fun WorkspaceFileService.replaceWorkspaceFile(
    source: WorkspaceFileRecord,
    target: String,
    revision: WorkspaceReplacementRevision,
    move: Boolean,
): WorkspaceFileRecord {
    require(source.relativePath != target) { "Source and destination are the same workspace file" }
    val observed = requireReplacementRevision(target, revision)
    val root = workspaceRoot().toRealPath()
    val resolveTarget = { resolveReplacementTarget(target, root) }
    val sourcePath = resolveManagedPath(source.relativePath)
    val sourceLease = if (move) WorkspaceStagingLease.create(sourcePath.parent) else null
    return sourceLease
        .use {
            stageLocalFileCopy({ resolveManagedPath(source.relativePath).also { require(it == sourcePath) } }, resolveTarget) {
                partial,
                destination,
                size,
                digest,
                ->
                WorkspaceStagingLease.create(destination.parent).use { lease ->
                    withDisplacedWorkspaceFile(destination, lease.directory, resolveTarget) { backup ->
                        val valid =
                            Files.isRegularFile(backup, NOFOLLOW_LINKS) &&
                                WorkspaceFilePaths.sha256(backup, cancellable = true, noFollowLinks = true) == revision.sha256
                        if (!valid) throw WorkspaceDestinationConflict(target)
                        preserveTextReplacementAccess(backup, partial)
                        require(resolveTarget() == destination) { "Workspace destination changed" }
                        publishStagedWorkspaceFile(partial, destination) { published ->
                            val updated =
                                (if (move) source else observed).copy(
                                    relativePath = target,
                                    originalName = if (move) destination.fileName.toString() else observed.originalName,
                                    mimeType = mimeDetector.detect(published),
                                    sizeBytes = size,
                                    sha256 = HexFormat.of().formatHex(digest),
                                    extractedText = null,
                                    updatedAt = Instant.now(),
                                )
                            if (sourceLease != null) {
                                retireReplacementSource(
                                    sourcePath,
                                    sourceLease.directory,
                                    { resolveReplacementTarget(source.relativePath, root) },
                                    updated,
                                ) {
                                    store.replaceWorkspaceFileByMove(source, observed, updated)
                                }
                            } else if (!store.reconcileWorkspaceFile(observed, updated)) {
                                throw WorkspaceDestinationConflict(target)
                            }
                            updated
                        }
                    }
                }
            }
        }.also {
            val operation = if (move) "move" else "copy"
            recordActivity("Workspace file transferred with replacement: ${it.relativePath}.", it.relativePath, operation)
        }
}

private fun WorkspaceFileService.requireReplacementRevision(
    target: String,
    revision: WorkspaceReplacementRevision,
): WorkspaceFileRecord {
    val observed = workspaceReplacementRecord(target)
    if (observed == null ||
        observed.id != revision.fileId ||
        observed.updatedAt.toString() != revision.updatedAt ||
        observed.sha256 != revision.sha256
    ) {
        throw WorkspaceDestinationConflict(target, workspaceReplacementRevision(target))
    }
    return observed
}

private fun retireReplacementSource(
    original: Path,
    stagingDirectory: Path,
    resolveSource: () -> Path,
    updated: WorkspaceFileRecord,
    persist: () -> Unit,
) {
    require(resolveSource() == original) { "Workspace source path changed during replacement" }
    withDisplacedWorkspaceFile(original, stagingDirectory, resolveSource) { backup ->
        require(
            Files.isRegularFile(backup, NOFOLLOW_LINKS) &&
                WorkspaceFilePaths.sha256(backup, cancellable = true, noFollowLinks = true) == updated.sha256,
        ) { "Workspace source changed during replacement" }
        persist()
    }
}

private fun resolveReplacementTarget(
    path: String,
    root: Path,
): Path = replacementTarget(path, root).also { require(!Files.isSymbolicLink(it)) { "Invalid workspace destination" } }

private fun replacementTarget(
    path: String,
    root: Path,
): Path {
    val parent = WorkspaceFileDirectories.existing(path.substringBeforeLast('/', ""), root, asSource = false)
    val target = parent.resolve(path.substringAfterLast('/'))
    WorkspaceFilePaths.requireUnmanagedSkillPath(target, root)
    return target
}
