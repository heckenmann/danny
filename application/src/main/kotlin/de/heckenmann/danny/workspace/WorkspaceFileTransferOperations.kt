/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.HexFormat
import java.util.UUID
import kotlin.io.path.name

/** Performs metadata-preserving file copies and moves within the managed workspace. */
internal class WorkspaceFileTransferOperations(
    private val findByPath: (String) -> WorkspaceFileRecord,
    private val resolvePath: (String) -> Path,
    private val prepareTarget: (String) -> Path,
    private val persist: (WorkspaceFileRecord) -> Unit,
    private val workspaceRoot: () -> Path,
    private val mimeDetector: WorkspaceMimeTypeDetector,
    private val sameVolume: (Path, Path) -> Boolean = { a, b -> Files.getFileStore(a) == Files.getFileStore(b) },
    private val recordActivity: (String, String?, String?, String?, Long?) -> Unit,
) {
    fun copy(
        sourcePath: String,
        targetPath: String,
    ): WorkspaceFileRecord {
        val sourceRecord = findByPath(sourcePath)
        val newRecord = sourceRecord.copy(id = UUID.randomUUID().toString(), importedAt = Instant.now())
        return copyLocalFileStaged({ resolvePath(sourceRecord.relativePath) }, { prepareTarget(targetPath) }) { target, size, digest ->
            updateRecord(newRecord, target, size, HexFormat.of().formatHex(digest)).also(persist)
        }.also { copied ->
            recordActivity(
                "Workspace file copied: ${sourceRecord.relativePath} to ${copied.relativePath}.",
                copied.relativePath,
                "copy",
                copied.mimeType,
                copied.sizeBytes,
            )
        }
    }

    fun move(
        sourcePath: String,
        targetPath: String,
    ): WorkspaceFileRecord {
        val sourceRecord = findByPath(sourcePath)
        val source = resolvePath(sourceRecord.relativePath)
        val target = prepareTarget(targetPath)
        val parent = requireNotNull(target.parent)
        val local = sameVolume(source, parent)
        checkLocalCopyCancellation()
        // Claim the directory entry once. A subsequent writer owns any new entry at source.
        val staging = Files.createTempDirectory(source.parent, ".move-")
        val claimed = staging.resolve(source.fileName)
        val moved =
            try {
                Files.move(source, claimed, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                try {
                    if (local) {
                        moveWithinVolume(sourceRecord, claimed, target)
                    } else {
                        copyLocalFileStaged({ claimed }, { prepareTarget(targetPath) }) { path, size, digest ->
                            updateRecord(sourceRecord, path, size, HexFormat.of().formatHex(digest)).also(persist)
                        }
                    }
                } catch (failure: Exception) {
                    try {
                        Files.createLink(source, claimed)
                        Files.delete(claimed)
                    } catch (restore: Exception) {
                        // A concurrent replacement wins. Leave the claimed version recoverable.
                        failure.addSuppressed(restore)
                    }
                    throw failure
                }
            } catch (failure: Exception) {
                try {
                    Files.delete(staging)
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
                throw failure
            }
        Files.delete(claimed)
        Files.delete(staging)
        recordActivity(
            "Workspace file moved: ${sourceRecord.relativePath} to ${moved.relativePath}.",
            moved.relativePath,
            "move",
            moved.mimeType,
            moved.sizeBytes,
        )
        return moved
    }

    /** Reuses the same inode on one volume and never replaces an existing destination. */
    private fun moveWithinVolume(
        sourceRecord: WorkspaceFileRecord,
        source: Path,
        target: Path,
    ): WorkspaceFileRecord {
        checkLocalCopyCancellation()
        return publishStagedWorkspaceFile(source, target) { published ->
            val moved =
                sourceRecord.copy(
                    relativePath = WorkspaceFilePaths.relativePath(published, workspaceRoot()),
                    originalName = published.name,
                    updatedAt = Instant.now(),
                )
            moved.also(persist)
        }
    }

    private fun updateRecord(
        source: WorkspaceFileRecord,
        target: Path,
        sizeBytes: Long,
        sha256: String,
    ): WorkspaceFileRecord =
        source.copy(
            relativePath = WorkspaceFilePaths.relativePath(target, workspaceRoot()),
            originalName = target.name,
            mimeType = mimeDetector.detect(target),
            sizeBytes = sizeBytes,
            sha256 = sha256,
            extractedText = source.extractedText.takeIf { source.sha256 == sha256 },
            updatedAt = Instant.now(),
        )
}
