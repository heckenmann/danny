/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.MAX_CANVAS_PREVIEW_SOURCE_BYTES
import de.heckenmann.danny.protocol.MAX_INLINE_WORKSPACE_PAYLOAD_BYTES
import de.heckenmann.danny.protocol.TextFileWriteIntent
import de.heckenmann.danny.protocol.WorkspaceDirectoryDeletion
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceSyncResult
import de.heckenmann.danny.workspace.FileRangeReadSessions
import de.heckenmann.danny.workspace.FileRangeSourceChanged
import de.heckenmann.danny.workspace.ManagedWorkspaceUploadService
import de.heckenmann.danny.workspace.WorkspaceBatchMutations
import de.heckenmann.danny.workspace.WorkspaceDownloadService
import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.WorkspaceTextEditorService
import de.heckenmann.danny.workspace.rangeSource
import de.heckenmann.danny.workspace.readWorkspacePreviewBytes
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

// The DesktopOnlyGrpcService is registered only with the embedded in-process server.
private const val EMBEDDED_WORKSPACE_FILE_OWNER = "embedded-desktop"

/** Maps managed workspace files to the neutral [WorkspaceFilePort]. */
@Component
class SpringWorkspaceFilePort(
    private val workspaceFileService: WorkspaceFileService,
    private val workspaceDownloadService: WorkspaceDownloadService,
    private val workspaceActivityEvents: WorkspaceFileActivityEventBus,
    private val workspaceUploadService: ManagedWorkspaceUploadService,
    private val textEditor: WorkspaceTextEditorService = WorkspaceTextEditorService(workspaceFileService),
) : WorkspaceFilePort {
    private val rangeReads = FileRangeReadSessions()
    private val batchMutations = WorkspaceBatchMutations(workspaceFileService)

    override fun applyMutations(mutations: List<WorkspaceMutation>): List<WorkspaceMutationOutcome> =
        protocolBoundary { batchMutations.apply(mutations) }

    override fun workspaceRoot(): String = protocolBoundary { workspaceFileService.workspaceRoot().toString() }

    override fun listFiles(): List<WorkspaceFile> =
        protocolBoundary {
            workspaceFileService.listFiles().map { record ->
                val modifiedAt =
                    runCatching {
                        Files
                            .getLastModifiedTime(workspaceFileService.resolveManagedPath(record.relativePath), NOFOLLOW_LINKS)
                            .toInstant()
                            .toString()
                    }.getOrNull()
                record.toProtocol(modifiedAt)
            }
        }

    override fun listDirectories(): List<String> = protocolBoundary { workspaceFileService.listDirectories() }

    override fun createDirectory(
        parentDirectory: String,
        name: String,
    ): String = protocolBoundary { workspaceFileService.createDirectory(parentDirectory, name) }

    override fun importFile(
        directory: String,
        name: String,
        bytes: ByteArray,
    ): WorkspaceFile =
        protocolBoundary {
            require(
                bytes.size.toLong() <= MAX_INLINE_WORKSPACE_PAYLOAD_BYTES,
            ) { "Inline workspace payload exceeds its limit; use a streamed upload." }
            workspaceFileService.importFile(directory, name, bytes).toProtocol()
        }

    override fun activeDownloads(): List<WorkspaceDownload> = protocolBoundary { workspaceDownloadService.activeDownloads() }

    override fun pauseDownload(id: String) = protocolBoundary { workspaceDownloadService.pauseDownload(id) }

    override fun resumeDownload(id: String) = protocolBoundary { workspaceDownloadService.resumeDownload(id) }

    override fun retryDownload(id: String) = protocolBoundary { workspaceDownloadService.retryDownload(id) }

    override fun cancelDownload(id: String) = protocolBoundary { workspaceDownloadService.cancelDownload(id) }

    override fun addDownloadListener(listener: () -> Unit): AutoCloseable = workspaceDownloadService.addListener(listener)

    override fun createManagedFile(
        directoryName: String,
        requestedName: String,
        bytes: ByteArray,
        mimeType: String?,
    ): WorkspaceFile =
        protocolBoundary { workspaceFileService.createManagedFile(directoryName, requestedName, bytes, mimeType).toProtocol() }

    override fun syncMetadataWithFilesystem(): WorkspaceSyncResult =
        protocolBoundary {
            workspaceFileService.syncMetadataWithFilesystem().let { result ->
                WorkspaceSyncResult(result.added, result.updated, result.removed, result.total)
            }
        }

    override fun renameFile(
        id: String,
        requestedName: String,
    ): WorkspaceFile = protocolBoundary { workspaceFileService.renameFile(id, requestedName).toProtocol() }

    override fun deleteFile(id: String): Boolean = protocolBoundary { workspaceFileService.deleteFile(id) }

    override fun deleteDirectory(
        relativePath: String,
        recursive: Boolean,
    ): WorkspaceDirectoryDeletion =
        protocolBoundary {
            workspaceFileService.deleteDirectory(relativePath, recursive).let {
                WorkspaceDirectoryDeletion(it.relativePath, it.recursive, it.deletedFiles, it.deletedMetadata)
            }
        }

    override fun openFileRead(fileId: String): WorkspaceFileRead =
        fileRangeBoundary {
            val ticket = rangeReads.open(EMBEDDED_WORKSPACE_FILE_OWNER, workspaceFileService.rangeSource(fileId))
            WorkspaceFileRead(ticket.id, ticket.size)
        }

    override fun readFileRange(
        sessionId: String,
        offset: Long,
        maximumBytes: Int,
    ): ByteArray = fileRangeBoundary { rangeReads.read(EMBEDDED_WORKSPACE_FILE_OWNER, sessionId, offset, maximumBytes) }

    override fun closeFileRead(sessionId: String) = rangeReads.close(EMBEDDED_WORKSPACE_FILE_OWNER, sessionId)

    private inline fun <T> fileRangeBoundary(operation: () -> T): T =
        protocolBoundary {
            try {
                operation()
            } catch (_: FileRangeSourceChanged) {
                throw WorkspaceFileException("Source file changed", "Reopen the workspace file before retrying.", retryable = true)
            } catch (_: IOException) {
                throw WorkspaceFileException("Could not read the file", "Check that the file is still in the workspace.", retryable = true)
            }
        }

    override fun readEditorText(fileId: String): WorkspaceEditorText =
        fileRangeBoundary {
            val result = textEditor.read(fileId)
            WorkspaceEditorText(result.format, result.text, result.revision)
        }

    override fun saveEditorText(
        fileId: String,
        text: String,
        expectedRevision: String,
    ): WorkspaceEditorSaveResult =
        fileRangeBoundary {
            try {
                val revision = TextFileWriteIntent.Replace(expectedRevision)
                val saved = textEditor.save(fileId, text, revision)
                WorkspaceEditorSaveResult.Saved(saved.toProtocol())
            } catch (failure: IllegalArgumentException) {
                if (failure.message?.startsWith("WRITE_CONFLICT:") != true) throw failure
                WorkspaceEditorSaveResult.Conflict
            }
        }

    override fun beginFileUpload(
        directory: String,
        name: String,
        sizeBytes: Long,
    ): String = uploadBoundary { workspaceUploadService.uploads.begin(EMBEDDED_WORKSPACE_FILE_OWNER, directory, name, sizeBytes) }

    override fun appendFileUpload(
        sessionId: String,
        offset: Long,
        bytes: ByteArray,
    ): Long = uploadBoundary { workspaceUploadService.uploads.append(EMBEDDED_WORKSPACE_FILE_OWNER, sessionId, offset, bytes) }

    override fun finishFileUpload(
        sessionId: String,
        sha256: ByteArray?,
    ): WorkspaceFile =
        uploadBoundary { workspaceUploadService.uploads.finish(EMBEDDED_WORKSPACE_FILE_OWNER, sessionId, sha256).toProtocol() }

    override fun abortFileUpload(sessionId: String) =
        uploadBoundary { workspaceUploadService.uploads.abort(EMBEDDED_WORKSPACE_FILE_OWNER, sessionId) }

    private inline fun <T> uploadBoundary(operation: () -> T): T =
        protocolBoundary {
            try {
                operation()
            } catch (failure: IOException) {
                throw failure.toWorkspaceUploadFailure()
            }
        }

    override fun readBytes(relativePath: String): ByteArray =
        protocolBoundary {
            readWorkspacePreviewBytes(workspaceFileService.resolveManagedPath(relativePath), MAX_CANVAS_PREVIEW_SOURCE_BYTES.toLong())
        }

    override fun addListener(listener: () -> Unit): AutoCloseable = workspaceActivityEvents.addListener { listener() }
}

private fun WorkspaceFileRecord.toProtocol(modifiedAt: String? = null): WorkspaceFile =
    WorkspaceFile(
        id = id,
        relativePath = relativePath,
        originalName = originalName,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        importedAt = importedAt.toString(),
        updatedAt = updatedAt.toString(),
        modifiedAt = modifiedAt,
    )
