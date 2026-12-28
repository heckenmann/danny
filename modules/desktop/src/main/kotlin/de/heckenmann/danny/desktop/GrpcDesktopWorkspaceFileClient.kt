/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.DesktopWorkspaceCreateDirectory
import de.heckenmann.danny.protocol.DesktopWorkspaceDeleteDirectory
import de.heckenmann.danny.protocol.DesktopWorkspaceRename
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
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.protocol.fromDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceEditorSave
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadClose
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadOpen
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadRange
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileValue
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUpload
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import io.grpc.Channel
import io.grpc.Context
import io.grpc.Status
import io.grpc.stub.StreamObserver
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit

/** Receives workspacefile state exclusively over the local gRPC channel. */
internal class GrpcDesktopWorkspaceFileClient(
    channel: Channel,
) : WorkspaceFilePort {
    private val blocking = DesktopWorkspaceFileServiceGrpc.newBlockingStub(channel)
    private val async = DesktopWorkspaceFileServiceGrpc.newStub(channel)
    private val empty = DesktopWorkspaceFileValue.getDefaultInstance()

    override fun workspaceRoot(): String = Json.decodeFromString(call { it.workspaceRoot(empty).json })

    override fun listFiles(): List<WorkspaceFile> = Json.decodeFromString(call { it.listFiles(empty).json })

    override fun listDirectories(): List<String> = Json.decodeFromString(call { it.listDirectories(empty).json })

    override fun createDirectory(
        parentDirectory: String,
        name: String,
    ): String = Json.decodeFromString(call { it.createDirectory(payload(DesktopWorkspaceCreateDirectory(parentDirectory, name))).json })

    override fun activeDownloads(): List<WorkspaceDownload> = Json.decodeFromString(call { it.activeDownloads(empty).json })

    override fun pauseDownload(id: String): Unit = Json.decodeFromString(call { it.pauseDownload(payload(id)).json })

    override fun resumeDownload(id: String): Unit = Json.decodeFromString(call { it.resumeDownload(payload(id)).json })

    override fun retryDownload(id: String): Unit = Json.decodeFromString(call { it.retryDownload(payload(id)).json })

    override fun cancelDownload(id: String): Unit = Json.decodeFromString(call { it.cancelDownload(payload(id)).json })

    override fun syncMetadataWithFilesystem(): WorkspaceSyncResult =
        Json.decodeFromString(call { it.syncMetadataWithFilesystem(empty).json })

    override fun renameFile(
        id: String,
        requestedName: String,
    ): WorkspaceFile = Json.decodeFromString(call { it.renameFile(payload(DesktopWorkspaceRename(id, requestedName))).json })

    override fun deleteFile(id: String): Boolean = Json.decodeFromString(call { it.deleteFile(payload(id)).json })

    override fun deleteDirectory(
        relativePath: String,
        recursive: Boolean,
    ): WorkspaceDirectoryDeletion =
        Json.decodeFromString(call { it.deleteDirectory(payload(DesktopWorkspaceDeleteDirectory(relativePath, recursive))).json })

    override fun applyMutations(mutations: List<WorkspaceMutation>): List<WorkspaceMutationOutcome> =
        Json.decodeFromString(call { it.applyMutations(payload(mutations)).json })

    override fun addListener(listener: () -> Unit): AutoCloseable = watch(async::watchFiles) { listener() }

    override fun addDownloadListener(listener: () -> Unit): AutoCloseable = watch(async::watchDownloads) { listener() }

    override fun importFile(
        directory: String,
        name: String,
        bytes: ByteArray,
    ): WorkspaceFile = Json.decodeFromString(call { it.importFile(upload(directory, name, bytes, null)).json })

    override fun createManagedFile(
        directoryName: String,
        requestedName: String,
        bytes: ByteArray,
        mimeType: String?,
    ): WorkspaceFile = Json.decodeFromString(call { it.createManagedFile(upload(directoryName, requestedName, bytes, mimeType)).json })

    override fun readBytes(relativePath: String): ByteArray = call { it.readBytes(payload(relativePath)).contents.toByteArray() }

    override fun openFileRead(fileId: String): WorkspaceFileRead {
        val request = DesktopWorkspaceFileReadOpen.newBuilder().setFileId(fileId).build()
        val message = call { it.openFileRead(request) }
        return WorkspaceFileRead(message.sessionId, message.sizeBytes)
    }

    override fun readFileRange(
        sessionId: String,
        offset: Long,
        maximumBytes: Int,
    ): ByteArray {
        val request =
            DesktopWorkspaceFileReadRange
                .newBuilder()
                .setSessionId(sessionId)
                .setOffset(offset)
                .setMaximumBytes(maximumBytes)
                .build()
        return call { it.readFileRange(request) }.contents.toByteArray()
    }

    override fun closeFileRead(sessionId: String) {
        val request = DesktopWorkspaceFileReadClose.newBuilder().setSessionId(sessionId).build()
        call { it.closeFileRead(request) }
    }

    override fun readEditorText(fileId: String): WorkspaceEditorText {
        val request = DesktopWorkspaceFileReadOpen.newBuilder().setFileId(fileId).build()
        val snapshot = call { it.readEditorText(request) }
        val format = WorkspaceTextEditorFormat.valueOf(snapshot.format.name.removePrefix("EDITOR_"))
        return WorkspaceEditorText(format, snapshot.text, snapshot.revision.takeIf { snapshot.hasRevision() })
    }

    override fun saveEditorText(
        fileId: String,
        text: String,
        expectedRevision: String,
    ): WorkspaceEditorSaveResult {
        val request =
            DesktopWorkspaceEditorSave
                .newBuilder()
                .setFileId(fileId)
                .setText(text)
                .setExpectedRevision(expectedRevision)
                .build()
        val result = call { it.saveEditorText(request) }
        return when {
            result.hasSavedFile() -> WorkspaceEditorSaveResult.Saved(Json.decodeFromString(result.savedFile.json))
            result.hasConflict() && result.conflict -> WorkspaceEditorSaveResult.Conflict
            else -> error("Invalid workspace text save response")
        }
    }

    override fun beginFileUpload(
        directory: String,
        name: String,
        sizeBytes: Long,
    ): String {
        val request =
            DesktopWorkspaceUploadBegin
                .newBuilder()
                .setDirectory(directory)
                .setName(name)
                .setSizeBytes(sizeBytes)
                .build()
        return call { it.beginFileUpload(request) }.sessionId
    }

    override fun appendFileUpload(
        sessionId: String,
        offset: Long,
        bytes: ByteArray,
    ): Long {
        val request =
            DesktopWorkspaceUploadChunk
                .newBuilder()
                .setSessionId(sessionId)
                .setOffset(offset)
                .setContents(ByteString.copyFrom(bytes))
                .build()
        return call { it.appendFileUpload(request) }.nextOffset
    }

    override fun finishFileUpload(
        sessionId: String,
        sha256: ByteArray?,
    ): WorkspaceFile {
        val request = DesktopWorkspaceUploadFinish.newBuilder().setSessionId(sessionId)
        sha256?.let { request.setSha256(ByteString.copyFrom(it)) }
        return Json.decodeFromString(call { it.finishFileUpload(request.build()).json })
    }

    override fun abortFileUpload(sessionId: String) {
        val request = DesktopWorkspaceUploadAbort.newBuilder().setSessionId(sessionId).build()
        call { it.abortFileUpload(request) }
    }

    private fun upload(
        directory: String,
        name: String,
        bytes: ByteArray,
        mimeType: String?,
    ): DesktopWorkspaceUpload =
        DesktopWorkspaceUpload
            .newBuilder()
            .setDirectory(directory)
            .setName(name)
            .setContents(ByteString.copyFrom(bytes))
            .apply { mimeType?.let { setMimeType(it) } }
            .build()

    private fun watch(
        start: (DesktopWorkspaceFileValue, StreamObserver<DesktopWorkspaceFileValue>) -> Unit,
        consume: (DesktopWorkspaceFileValue) -> Unit,
    ): AutoCloseable {
        val context = Context.current().withCancellation()
        val observer =
            object : StreamObserver<DesktopWorkspaceFileValue> {
                override fun onNext(value: DesktopWorkspaceFileValue) {
                    if (!context.isCancelled) consume(value)
                }

                override fun onError(error: Throwable) {
                    val status = Status.fromThrowable(error).code
                    if (!context.isCancelled &&
                        status != Status.Code.CANCELLED
                    ) {
                        logger.warn("Desktop workspacefile updates ended: {}", status)
                    }
                    context.cancel(null)
                }

                override fun onCompleted() {
                    context.cancel(null)
                }
            }
        try {
            context.run { start(empty, observer) }
        } catch (failure: Exception) {
            context.cancel(null)
            throw failure
        }
        return AutoCloseable { context.cancel(null) }
    }

    private inline fun <reified T> payload(value: T): DesktopWorkspaceFileValue =
        DesktopWorkspaceFileValue.newBuilder().setJson(Json.encodeToString(value)).build()

    private fun <T> call(block: (DesktopWorkspaceFileServiceGrpc.DesktopWorkspaceFileServiceBlockingStub) -> T): T =
        try {
            block(blocking.withDeadlineAfter(30, TimeUnit.SECONDS))
        } catch (failure: Exception) {
            throw failure.fromDesktopRpcFailure()
        }

    private companion object {
        val logger = LoggerFactory.getLogger(GrpcDesktopWorkspaceFileClient::class.java)
    }
}
