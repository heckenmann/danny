/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import java.nio.file.Path
import kotlin.io.path.deleteIfExists

/** Removes managed files and metadata while sharing the same workspace mutation lock as writes. */
internal class WorkspaceFileDeletionOperations(
    private val store: WorkspaceFileStore,
    private val syncOperations: WorkspaceFileSyncOperations,
    private val workspaceRoot: () -> Path,
    private val resolveManagedPath: (String) -> Path,
    private val recordActivity: (String, String, String) -> Unit,
) {
    fun file(id: String): Boolean =
        syncOperations.managedMutation {
            val record = store.getWorkspaceFile(id) ?: return@managedMutation false
            deleteManagedRecord(record)
        }

    /** Validates a typed document and deletes its record within the same managed mutation as saves. */
    fun structuredDocument(
        id: String,
        verifyCurrent: () -> WorkspaceFileRecord,
    ): Boolean =
        syncOperations.managedMutation {
            val expected = verifyCurrent()
            require(expected.id == id && store.getWorkspaceFile(id) == expected) { "WRITE_CONFLICT: workspace record changed" }
            deleteManagedRecord(expected)
        }

    private fun deleteManagedRecord(record: WorkspaceFileRecord): Boolean {
        val root = workspaceRoot()
        val relative = WorkspaceFilePaths.normalizeRelativePath(record.relativePath)
        WorkspaceFilePaths.resolveWorkspacePath(relative, root)
        if (readDirectWorkspaceAttributes(root, relative, rejectInvalid = true) != null) {
            resolveManagedPath(relative).deleteIfExists()
        }
        return store.deleteWorkspaceFile(record.id).also { deleted ->
            if (deleted) recordActivity("Workspace file deleted: ${record.relativePath}.", record.relativePath, "delete")
        }
    }

    /** Deletes a workspace directory, optionally including all nested files and directories. */
    fun directory(
        relativePath: String,
        recursive: Boolean = false,
    ): WorkspaceDirectoryDeletion =
        syncOperations.managedMutation {
            deleteWorkspaceDirectory(
                root = workspaceRoot(),
                requestedPath = relativePath,
                recursive = recursive,
                records = store.listWorkspaceFiles(),
                deleteMetadata = store::deleteWorkspaceFile,
            ).also { result ->
                recordActivity(
                    "Workspace directory deleted: ${result.relativePath} " +
                        "(recursive=${result.recursive}, files=${result.deletedFiles}).",
                    result.relativePath,
                    "delete-directory",
                )
            }
        }
}
