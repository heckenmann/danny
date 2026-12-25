/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.MAX_INLINE_WORKSPACE_PAYLOAD_BYTES
import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Path
import kotlin.io.path.writeBytes

/** Keeps workspace import and application-owned file creation separate from the service facade. */
internal class WorkspaceFileImportOperations(
    private val dataRoot: () -> Path,
    private val resolveDirectory: (String) -> Path,
    private val recordFile: (Path, String, String?) -> WorkspaceFileRecord,
    private val recordActivity: (String, String?, String?, String?, Long?) -> Unit,
) {
    fun importFile(
        source: File,
        publish: (String, String, Path) -> WorkspaceFileRecord = ::importVerifiedFile,
    ): WorkspaceFileRecord =
        WorkspaceStagingLease.create(dataRoot()).use { staging ->
            LocalFileRangeSource { source.toPath().toRealPath() }.openFileRead().use { input ->
                StagedFileWrite.open(staging.directory, input.sizeBytes).use { writer ->
                    var offset = 0L
                    while (offset < input.sizeBytes) {
                        ensureImportActive()
                        val count = minOf(input.sizeBytes - offset, MAX_WORKSPACE_UPLOAD_CHUNK_BYTES.toLong()).toInt()
                        offset = writer.append(offset, input.readRange(offset, count))
                    }
                    ensureImportActive()
                    check(input.readRange(offset, 1).isEmpty()) { "Workspace import source changed." }
                    writer.finish(null) { publish("imports", source.name, it) }
                }
            }
        }

    fun importFile(
        originalName: String,
        bytes: ByteArray,
    ): WorkspaceFileRecord = importFile("imports", originalName, bytes)

    fun importFile(
        directoryName: String,
        originalName: String,
        bytes: ByteArray,
    ): WorkspaceFileRecord {
        requireSize(bytes.size.toLong())
        val destination = WorkspaceFilePaths.uniqueDestination(resolveDirectory(directoryName), originalName)
        destination.writeBytes(bytes)
        return recordImported(destination, originalName)
    }

    /** Imports a complete, verified staged upload without reopening the legacy whole-file bytes path. */
    fun importVerifiedFile(
        directoryName: String,
        originalName: String,
        partial: Path,
    ): WorkspaceFileRecord {
        val safeName = WorkspaceFilePaths.safeFileName(originalName)
        require(safeName.trimEnd(' ', '.').isNotBlank()) { "Invalid workspace file name" }
        val destination = WorkspaceFilePaths.uniqueDestination(resolveDirectory(directoryName), safeName)
        val record = publishStagedWorkspaceFile(partial, destination) { recordFile(it, safeName, null) }
        reportImported(record)
        return record
    }

    fun createManagedFile(
        directoryName: String,
        requestedName: String,
        bytes: ByteArray,
        mimeType: String?,
    ): WorkspaceFileRecord {
        requireSize(bytes.size.toLong())
        val directory = resolveDirectory(WorkspaceFilePaths.safeDirectoryName(directoryName))
        val destination = WorkspaceFilePaths.uniqueDestination(directory, requestedName)
        val record =
            WorkspaceStagingLease.create(dataRoot()).use { staging ->
                StagedFileWrite.open(staging.directory, bytes.size.toLong()).use { writer ->
                    var offset = 0
                    while (offset < bytes.size) {
                        val count = minOf(bytes.size - offset, MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)
                        offset = writer.append(offset.toLong(), bytes.copyOfRange(offset, offset + count)).toInt()
                    }
                    writer.finish(null) { partial ->
                        publishStagedWorkspaceFile(partial, destination) { recordFile(it, requestedName, mimeType) }
                    }
                }
            }
        return record.also {
            recordActivity("Workspace file created: ${it.relativePath}.", it.relativePath, "create", it.mimeType, it.sizeBytes)
        }
    }

    private fun recordImported(
        destination: Path,
        originalName: String,
    ): WorkspaceFileRecord = recordFile(destination, originalName, null).also(::reportImported)

    private fun reportImported(record: WorkspaceFileRecord) {
        recordActivity("Workspace file imported: ${record.relativePath}.", record.relativePath, "import", record.mimeType, record.sizeBytes)
    }

    private fun ensureImportActive() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Workspace import cancelled.")
    }

    private fun requireSize(size: Long) {
        require(size <= MAX_INLINE_WORKSPACE_PAYLOAD_BYTES) {
            "Inline workspace payload exceeds ${MAX_INLINE_WORKSPACE_PAYLOAD_BYTES / 1024 / 1024} MiB"
        }
    }
}
