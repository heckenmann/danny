/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.DesktopWorkspaceCreateDirectory
import de.heckenmann.danny.protocol.DesktopWorkspaceDeleteDirectory
import de.heckenmann.danny.protocol.DesktopWorkspaceRename
import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.toDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceBytes
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceEditorFormat
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceEditorSave
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceEditorText
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadClose
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadClosed
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadOpen
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadRange
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadTicket
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileValue
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUpload
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAborted
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAck
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadTicket
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.reactor.mono
import kotlinx.serialization.json.Json
import org.springframework.stereotype.Component
import reactor.core.Disposable
import java.util.concurrent.atomic.AtomicReference

/** Keeps workspacefile operations behind the same-process desktop transport. */
@Component
class GrpcDesktopWorkspaceFileService(
    private val port: WorkspaceFilePort,
) : DesktopWorkspaceFileServiceGrpc.DesktopWorkspaceFileServiceImplBase(),
    DesktopOnlyGrpcService {
    override fun workspaceRoot(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.workspaceRoot() }

    override fun listFiles(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.listFiles() }

    override fun listDirectories(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.listDirectories() }

    override fun createDirectory(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopWorkspaceCreateDirectory>(request.json)
        port.createDirectory(input.parentDirectory, input.name)
    }

    override fun activeDownloads(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.activeDownloads() }

    override fun pauseDownload(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.pauseDownload(Json.decodeFromString<String>(request.json)) }

    override fun resumeDownload(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.resumeDownload(Json.decodeFromString<String>(request.json)) }

    override fun retryDownload(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.retryDownload(Json.decodeFromString<String>(request.json)) }

    override fun cancelDownload(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.cancelDownload(Json.decodeFromString<String>(request.json)) }

    override fun syncMetadataWithFilesystem(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.syncMetadataWithFilesystem() }

    override fun renameFile(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopWorkspaceRename>(request.json)
        port.renameFile(input.id, input.requestedName)
    }

    override fun deleteFile(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.deleteFile(Json.decodeFromString<String>(request.json)) }

    override fun deleteDirectory(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) {
        val input = Json.decodeFromString<DesktopWorkspaceDeleteDirectory>(request.json)
        port.deleteDirectory(input.relativePath, input.recursive)
    }

    override fun applyMutations(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.applyMutations(Json.decodeFromString<List<WorkspaceMutation>>(request.json)) }

    override fun watchFiles(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = subscribe(responseObserver) { publish -> port.addListener { publish(DesktopWorkspaceFileValue.getDefaultInstance()) } }

    override fun watchDownloads(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = subscribe(responseObserver) { publish -> port.addDownloadListener { publish(DesktopWorkspaceFileValue.getDefaultInstance()) } }

    override fun importFile(
        request: DesktopWorkspaceUpload,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) { port.importFile(request.directory, request.name, request.contents.toByteArray()) }

    override fun createManagedFile(
        request: DesktopWorkspaceUpload,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) {
        port.createManagedFile(
            request.directory,
            request.name,
            request.contents.toByteArray(),
            request.mimeType.takeIf { request.hasMimeType() },
        )
    }

    override fun readBytes(
        request: DesktopWorkspaceFileValue,
        responseObserver: StreamObserver<DesktopWorkspaceBytes>,
    ) {
        val result =
            try {
                DesktopWorkspaceBytes
                    .newBuilder()
                    .setContents(
                        ByteString.copyFrom(port.readBytes(Json.decodeFromString(request.json))),
                    ).build()
            } catch (failure: Exception) {
                responseObserver.onError(failure.toDesktopRpcFailure())
                return
            }
        responseObserver.onNext(result)
        responseObserver.onCompleted()
    }

    override fun openFileRead(
        request: DesktopWorkspaceFileReadOpen,
        responseObserver: StreamObserver<DesktopWorkspaceFileReadTicket>,
    ) = respondTyped(responseObserver) {
        val ticket = port.openFileRead(request.fileId)
        DesktopWorkspaceFileReadTicket
            .newBuilder()
            .setSessionId(ticket.sessionId)
            .setSizeBytes(ticket.sizeBytes)
            .build()
    }

    override fun readFileRange(
        request: DesktopWorkspaceFileReadRange,
        responseObserver: StreamObserver<DesktopWorkspaceBytes>,
    ) = respondTyped(responseObserver) {
        val content = port.readFileRange(request.sessionId, request.offset, request.maximumBytes)
        DesktopWorkspaceBytes.newBuilder().setContents(ByteString.copyFrom(content)).build()
    }

    override fun closeFileRead(
        request: DesktopWorkspaceFileReadClose,
        responseObserver: StreamObserver<DesktopWorkspaceFileReadClosed>,
    ) = respondTyped(responseObserver) {
        port.closeFileRead(request.sessionId)
        DesktopWorkspaceFileReadClosed.getDefaultInstance()
    }

    override fun readEditorText(
        request: DesktopWorkspaceFileReadOpen,
        responseObserver: StreamObserver<DesktopWorkspaceEditorText>,
    ) = respondTyped(responseObserver) {
        val snapshot = port.readEditorText(request.fileId)
        DesktopWorkspaceEditorText
            .newBuilder()
            .setFormat(DesktopWorkspaceEditorFormat.valueOf("EDITOR_" + snapshot.format.name))
            .setText(snapshot.text)
            .apply { snapshot.revision?.let { revision = it } }
            .build()
    }

    override fun saveEditorText(
        request: DesktopWorkspaceEditorSave,
        responseObserver: StreamObserver<DesktopWorkspaceEditorSaveResult>,
    ) = respondTyped(responseObserver) {
        val response = DesktopWorkspaceEditorSaveResult.newBuilder()
        when (val result = port.saveEditorText(request.fileId, request.text, request.expectedRevision)) {
            is WorkspaceEditorSaveResult.Saved ->
                response.setSavedFile(
                    DesktopWorkspaceFileValue.newBuilder().setJson(Json.encodeToString(result.file)).build(),
                )
            WorkspaceEditorSaveResult.Conflict -> response.setConflict(true)
        }
        response.build()
    }

    override fun beginFileUpload(
        request: DesktopWorkspaceUploadBegin,
        responseObserver: StreamObserver<DesktopWorkspaceUploadTicket>,
    ) = respondTyped(responseObserver) {
        val session = port.beginFileUpload(request.directory, request.name, request.sizeBytes)
        DesktopWorkspaceUploadTicket.newBuilder().setSessionId(session).build()
    }

    override fun appendFileUpload(
        request: DesktopWorkspaceUploadChunk,
        responseObserver: StreamObserver<DesktopWorkspaceUploadAck>,
    ) = respondTyped(responseObserver) {
        require(request.contents.size() in 1..MAX_WORKSPACE_UPLOAD_CHUNK_BYTES) { "Invalid workspace upload chunk size" }
        val nextOffset = port.appendFileUpload(request.sessionId, request.offset, request.contents.toByteArray())
        DesktopWorkspaceUploadAck.newBuilder().setNextOffset(nextOffset).build()
    }

    override fun finishFileUpload(
        request: DesktopWorkspaceUploadFinish,
        responseObserver: StreamObserver<DesktopWorkspaceFileValue>,
    ) = respond(responseObserver) {
        require(!request.hasSha256() || request.sha256.size() == 32) { "Invalid workspace upload checksum" }
        port.finishFileUpload(request.sessionId, request.sha256.toByteArray().takeIf { request.hasSha256() })
    }

    override fun abortFileUpload(
        request: DesktopWorkspaceUploadAbort,
        responseObserver: StreamObserver<DesktopWorkspaceUploadAborted>,
    ) = respondTyped(responseObserver) {
        port.abortFileUpload(request.sessionId)
        DesktopWorkspaceUploadAborted.getDefaultInstance()
    }

    private fun subscribe(
        observer: StreamObserver<DesktopWorkspaceFileValue>,
        register: ((DesktopWorkspaceFileValue) -> Unit) -> AutoCloseable,
    ) {
        val stream = observer as ServerCallStreamObserver<DesktopWorkspaceFileValue>
        val lock = Any()
        var registration: AutoCloseable? = null
        stream.setOnCancelHandler {
            val active = synchronized(lock) { registration.also { registration = null } }
            active?.close()
        }
        synchronized(lock) {
            if (stream.isCancelled) return
            try {
                registration =
                    register { value ->
                        synchronized(lock) { if (!stream.isCancelled) stream.onNext(value) }
                    }
            } catch (failure: Exception) {
                if (!stream.isCancelled) stream.onError(failure.toDesktopRpcFailure())
            }
        }
    }

    private inline fun <reified T> payload(value: T): DesktopWorkspaceFileValue =
        DesktopWorkspaceFileValue.newBuilder().setJson(Json.encodeToString(value)).build()

    private inline fun <reified T> respond(
        observer: StreamObserver<DesktopWorkspaceFileValue>,
        crossinline operation: suspend () -> T,
    ) = respondTyped(observer) { payload(operation()) }

    private fun <T : Any> respondTyped(
        observer: StreamObserver<T>,
        operation: suspend () -> T,
    ) {
        val stream = observer as ServerCallStreamObserver<T>
        val subscription = AtomicReference<Disposable?>()
        stream.setOnCancelHandler { subscription.getAndSet(null)?.dispose() }
        val active =
            mono(Dispatchers.IO) { operation() }.subscribe(
                {
                    if (!stream.isCancelled) {
                        stream.onNext(it)
                        stream.onCompleted()
                    }
                },
                { if (!stream.isCancelled) stream.onError(it.toDesktopRpcFailure()) },
            )
        subscription.set(active)
        if (stream.isCancelled) subscription.getAndSet(null)?.dispose()
    }
}
