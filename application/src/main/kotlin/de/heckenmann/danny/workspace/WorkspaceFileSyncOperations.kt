/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import java.io.IOException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.concurrent.locks.ReentrantLock

/** Synchronizes managed workspace files with persisted metadata. */
internal class WorkspaceFileSyncOperations(
    private val store: WorkspaceFileStore,
    private val workspaceRoot: () -> Path,
    private val mimeDetector: WorkspaceMimeTypeDetector,
    private val recordActivity: (String, String?, String?, String?, Long?) -> Unit,
    private val automaticBudget: () -> WorkspaceReconciliationBudget = { WorkspaceReconciliationBudget() },
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private val reconciliation = ReentrantLock()
    private val observations = WorkspaceObservationCache()
    private var lastExplicitSync: Long? = null

    /** Serialize application-owned mutations with discovery so a partially published file cannot acquire another ID. */
    fun <T> managedMutation(operation: () -> T): T {
        reconciliation.lockInterruptibly()
        try {
            return operation()
        } finally {
            reconciliation.unlock()
        }
    }

    /** Rejects an interrupted transfer before waiting for the mutation lock or resolving metadata. */
    fun <T> managedTransfer(operation: () -> T): T {
        checkLocalCopyCancellation()
        return managedMutation(operation)
    }

    /** Preserve an ID lookup's identity even if a concurrent writer replaces the row. */
    fun resolveFile(
        id: String?,
        path: String?,
        readContent: Boolean = true,
    ): WorkspaceFileRecord? {
        val byId = id?.let(store::getWorkspaceFile)
        val relative = byId?.relativePath ?: path ?: return null
        val refreshed = refreshFile(relative, readContent = readContent)
        return refreshed?.takeIf { byId == null || it.id == byId.id }
    }

    /** Resolves an existing ID without hashing the entire file for every bounded range read. */
    fun resolveRangePath(id: String): Path {
        val record =
            store.getWorkspaceFile(id) ?: throw WorkspaceFileException(
                summary = "File not found",
                detail = "The requested workspace file was not found. Import the file or check the path.",
                retryable = false,
            )
        val relative = canonicalRelativePath(record.relativePath)
        val root = workspaceRoot().toRealPath()
        requireNotNull(readDirectWorkspaceAttributes(root, relative, rejectInvalid = true)) { "Workspace file does not exist" }
        return WorkspaceFilePaths.resolveManagedPath(relative, root)
    }

    /** Resolves or registers a workspace path without reading its content before a bounded session. */
    fun resolveFileForRange(path: String): WorkspaceFileRecord? = refreshFile(path, readContent = false)

    /** Refresh a known relative file directly; never scan neighboring files to answer a path lookup. */
    private fun refreshFile(
        path: String,
        readContent: Boolean = true,
    ): WorkspaceFileRecord? =
        withReconciliation {
            val relative = canonicalRelativePath(path)
            val root = workspaceRoot().toRealPath()
            val candidate = WorkspaceFilePaths.resolveWorkspacePath(relative, root)
            require(root.relativize(candidate).joinToString("/") == relative) { "Workspace file path must be canonical" }
            val expected = store.recordAtWorkspacePath(relative)
            val attributes = readDirectWorkspaceAttributes(root, relative, rejectInvalid = true)
            if (attributes == null) {
                observations.forget(expected?.relativePath ?: relative)
                if (expected != null && !store.deleteWorkspaceFileIfCurrent(expected)) throw reconciliationPending()
                if (expected != null) lastExplicitSync = null
                return@withReconciliation null
            }
            val current = reconcileEntry(root, relative, expected, attributes, budget = null, force = false, readContent = readContent)
            // A point lookup can publish one external change without reconciling its siblings.
            if (current != expected) lastExplicitSync = null
            current
        }

    /** Reconcile a bounded snapshot before a list or search; never return a silently truncated snapshot. */
    fun listFreshFiles(): List<WorkspaceFileRecord> =
        withReconciliation {
            if (lastExplicitSync?.let { nanoTime() - it <= 5_000_000_000L } == true) return@withReconciliation store.listWorkspaceFiles()
            try {
                reconcileAll(automaticBudget())
            } catch (_: WorkspaceReconciliationLimitException) {
                throw explicitSyncRequired()
            }
            store.listWorkspaceFiles()
        }

    /** A user-requested full sync always verifies content, even when the file attributes appear unchanged. */
    fun syncMetadataWithFilesystem(): WorkspaceSyncResult =
        withReconciliation {
            lastExplicitSync = null
            reconcileAll(null).also {
                lastExplicitSync = nanoTime()
                recordActivity(
                    "Workspace files synchronized: added=${it.added} updated=${it.updated} removed=${it.removed}.",
                    null,
                    "sync",
                    null,
                    null,
                )
            }
        }

    /** Keep a verified application-owned write available without hashing the same bytes again on the next list. */
    fun rememberWrite(
        record: WorkspaceFileRecord,
        before: BasicFileAttributes,
        beforeChangeTime: FileTime?,
    ) {
        try {
            val root = workspaceRoot().toRealPath()
            val relative = canonicalRelativePath(record.relativePath)
            val after = readDirectWorkspaceAttributes(root, relative)
            if (after == null) {
                observations.forget(record.relativePath)
                return
            }
            val afterChangeTime = readWorkspaceChangeTime(root.resolve(relative))
            if (before.sameWorkspaceFileVersion(after) && after.size() == record.sizeBytes && beforeChangeTime == afterChangeTime) {
                observations.remember(record, after, afterChangeTime)
            } else {
                observations.forget(record.relativePath)
            }
        } catch (_: IOException) {
            // Metadata was already persisted; the next read will revalidate the path.
            observations.forget(record.relativePath)
        } catch (_: SecurityException) {
            observations.forget(record.relativePath)
        }
    }

    private fun reconcileAll(budget: WorkspaceReconciliationBudget?): WorkspaceSyncResult {
        val root = workspaceRoot().toRealPath()
        val existing = store.listWorkspaceFiles()
        val unvisited = existing.associateBy { canonicalRelativePath(it.relativePath) }.toMutableMap()
        if (unvisited.size != existing.size) throw reconciliationUnavailable()
        var added = 0
        var updated = 0
        WorkspaceFilePaths.visitUnmanagedEntries(
            root,
            directory = { budget?.visit() },
            file = { path ->
                budget?.visit()
                val relative = WorkspaceFilePaths.relativePath(path, root)
                if (!isWorkspaceTransferPartial(path)) {
                    val expected = unvisited.remove(relative)
                    val attributes = readDirectWorkspaceAttributes(root, relative) ?: throw reconciliationPending()
                    val record = reconcileEntry(root, relative, expected, attributes, budget, force = budget == null)
                    if (expected == null) {
                        added++
                    } else if (record != expected) {
                        updated++
                    }
                }
            },
        )
        val removed =
            unvisited.values.count { record ->
                // The walk completed. Recheck before deleting metadata; an unavailable path is not a missing file.
                val relative = canonicalRelativePath(record.relativePath)
                if (!isOrdinaryPath(root, relative) || readDirectWorkspaceAttributes(root, relative) == null) {
                    observations.forget(record.relativePath)
                    store.deleteWorkspaceFileIfCurrent(record)
                } else {
                    false
                }
            }
        return WorkspaceSyncResult(added = added, updated = updated, removed = removed, total = store.listWorkspaceFiles().size)
    }

    private fun isOrdinaryPath(
        root: Path,
        relative: String,
    ): Boolean =
        try {
            WorkspaceFilePaths.resolveWorkspacePath(relative, root)
            true
        } catch (_: IllegalArgumentException) {
            // Reserved or invalid paths must not retain an ordinary metadata entry.
            false
        }

    private fun reconcileEntry(
        root: Path,
        relative: String,
        expected: WorkspaceFileRecord?,
        attributes: BasicFileAttributes,
        budget: WorkspaceReconciliationBudget?,
        force: Boolean,
        readContent: Boolean = true,
    ): WorkspaceFileRecord {
        val changeTime = readWorkspaceChangeTime(root.resolve(relative))
        if (!force && expected != null && expected.relativePath == relative && observations.matches(expected, attributes, changeTime)) {
            return expected
        }
        if (!readContent || budget != null && !budget.reserveHash(attributes.size())) {
            return reconcileWithoutContent(root, relative, expected, attributes, changeTime)
        }
        val observation =
            observeWorkspaceFile(root, relative, expected, mimeDetector, attributes, changeTime) ?: throw reconciliationPending()
        val observed = observation.record
        val record =
            if (expected != null && observed.copy(updatedAt = expected.updatedAt) == expected) {
                expected
            } else {
                if (!store.reconcileWorkspaceFile(expected, observed)) throw reconciliationPending()
                observed
            }
        observations.remember(record, observation.attributes, observation.changeTime)
        return record
    }

    private fun reconcileWithoutContent(
        root: Path,
        relative: String,
        expected: WorkspaceFileRecord?,
        attributes: BasicFileAttributes,
        changeTime: FileTime?,
    ): WorkspaceFileRecord {
        val observed = observeWorkspaceFileWithoutContent(root, relative, expected, attributes, changeTime) ?: throw reconciliationPending()
        val record = if (expected != null && observed.copy(updatedAt = expected.updatedAt) == expected) expected else observed
        if (record !== expected && !store.reconcileWorkspaceFile(expected, record)) throw reconciliationPending()
        observations.forget(relative)
        return record
    }

    private fun canonicalRelativePath(path: String): String {
        val relative = path.replace('\\', '/')
        require(
            !relative.startsWith('/') &&
                relative.none { it.isISOControl() || it == ':' } &&
                relative.split('/').none { it.isBlank() || it == "." || it == ".." },
        ) { "Workspace file path must be relative" }
        return relative
    }

    private fun <T> withReconciliation(operation: () -> T): T {
        if (!reconciliation.tryLock()) throw reconciliationPending()
        try {
            return operation()
        } catch (_: IOException) {
            throw reconciliationUnavailable()
        } catch (_: SecurityException) {
            throw reconciliationUnavailable()
        } finally {
            reconciliation.unlock()
        }
    }

    private fun reconciliationPending() =
        WorkspaceFileException(
            summary = "Workspace metadata is being reconciled",
            detail = "Retry the operation or synchronize the workspace after the file operation finishes.",
            retryable = true,
        )

    private fun reconciliationUnavailable() =
        WorkspaceFileException(
            summary = "Workspace metadata could not be reconciled",
            detail = "Check file availability and permissions, then retry or synchronize the workspace.",
            retryable = true,
        )

    private fun explicitSyncRequired() =
        WorkspaceFileException(
            summary = "Workspace metadata requires a full synchronization",
            detail = "Run workspace sync to reconcile large trees or use a known relative file path.",
            retryable = true,
        )
}
