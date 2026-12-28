/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadClose
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadOpen
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileReadRange
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceFileValue
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.ManagedWorkspaceUploadService
import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.SPARSE
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the binary desktop transport against real workspace staging and publication. */
class DesktopWorkspaceStreamingIntegrationTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `desktop batch returns conflicts and publishes independent transfers in order`() =
        withWorkspace { stub, files ->
            val first = files.createManagedFile("source", "notes.txt", "original".toByteArray(), "text/plain")
            val second = files.createManagedFile("source", "other.txt", "copy".toByteArray(), "text/plain")
            val target = files.createManagedFile("target", "notes.txt", "keep".toByteArray(), "text/plain")
            val mutations: List<WorkspaceMutation> =
                listOf(
                    WorkspaceMutation.Transfer(WorkspaceMutationSource.File(first.id), "target", move = true),
                    WorkspaceMutation.Transfer(WorkspaceMutationSource.File(second.id), "target", move = false),
                )
            val request = DesktopWorkspaceFileValue.newBuilder().setJson(Json.encodeToString(mutations)).build()

            val results = Json.decodeFromString<List<WorkspaceMutationOutcome>>(stub.applyMutations(request).json)

            assertEquals(
                listOf(
                    WorkspaceMutationOutcome.Conflict(
                        "target/notes.txt",
                        WorkspaceReplacementRevision(target.id, target.updatedAt.toString(), requireNotNull(target.sha256)),
                    ),
                    WorkspaceMutationOutcome.Applied("target/other.txt"),
                ),
                results,
            )
            assertEquals("keep", Files.readString(files.workspaceRoot().resolve("target/notes.txt")))
            assertEquals("copy", Files.readString(files.workspaceRoot().resolve("target/other.txt")))
            assertEquals("original", Files.readString(files.workspaceRoot().resolve("source/notes.txt")))
        }

    @Test
    fun `large discovered file exposes unknown metadata and remains readable over grpc`() =
        withWorkspace { stub, files ->
            val path = files.workspaceRoot().resolve("large.bin")
            val end = 256L * 1024 * 1024
            FileChannel.open(path, CREATE_NEW, WRITE, SPARSE).use { it.write(ByteBuffer.wrap(byteArrayOf(42)), end) }
            val listed =
                Json
                    .decodeFromString<List<WorkspaceFile>>(
                        stub.listFiles(DesktopWorkspaceFileValue.getDefaultInstance()).json,
                    ).single()
            assertNull(listed.sha256)
            assertEquals(end + 1, listed.sizeBytes)
            val read = stub.openFileRead(DesktopWorkspaceFileReadOpen.newBuilder().setFileId(listed.id).build())
            val chunk =
                stub.readFileRange(
                    DesktopWorkspaceFileReadRange
                        .newBuilder()
                        .setSessionId(read.sessionId)
                        .setOffset(end)
                        .setMaximumBytes(1)
                        .build(),
                )
            assertContentEquals(byteArrayOf(42), chunk.contents.toByteArray())
            stub.closeFileRead(DesktopWorkspaceFileReadClose.newBuilder().setSessionId(read.sessionId).build())
        }

    @Test
    fun `completed upload becomes readable only after checksum validation`() =
        withWorkspace { stub, files ->
            val first = ByteArray(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES) { it.toByte() }
            val last = byteArrayOf(21, 22, 23)
            val size = first.size.toLong() + last.size
            val upload = stub.beginFileUpload(begin(size)).sessionId
            assertEquals(first.size.toLong(), stub.appendFileUpload(chunk(upload, 0, first)).nextOffset)
            assertEquals(size, stub.appendFileUpload(chunk(upload, first.size.toLong(), last)).nextOffset)
            assertTrue(files.listFiles().isEmpty())

            val sha256 = MessageDigest.getInstance("SHA-256").apply { update(first) }.digest(last)
            val published =
                stub.finishFileUpload(
                    DesktopWorkspaceUploadFinish
                        .newBuilder()
                        .setSessionId(upload)
                        .setSha256(ByteString.copyFrom(sha256))
                        .build(),
                )
            val file = Json.decodeFromString<WorkspaceFile>(published.json)
            assertEquals(size, file.sizeBytes)
            assertEquals(file.id, files.listFiles().single().id)

            val read = stub.openFileRead(DesktopWorkspaceFileReadOpen.newBuilder().setFileId(file.id).build())
            assertEquals(size, read.sizeBytes)
            val request =
                DesktopWorkspaceFileReadRange
                    .newBuilder()
                    .setSessionId(read.sessionId)
                    .setOffset(first.size.toLong())
                    .setMaximumBytes(32)
                    .build()
            assertContentEquals(last, stub.readFileRange(request).contents.toByteArray())
            stub.closeFileRead(DesktopWorkspaceFileReadClose.newBuilder().setSessionId(read.sessionId).build())
            assertNoPartialFiles()
        }

    @Test
    fun `cancelled upload removes the partial file and never registers content`() =
        withWorkspace { stub, files ->
            val upload = stub.beginFileUpload(begin(10)).sessionId
            assertEquals(1L, stub.appendFileUpload(chunk(upload, 0, byteArrayOf(21))).nextOffset)
            stub.abortFileUpload(DesktopWorkspaceUploadAbort.newBuilder().setSessionId(upload).build())
            assertTrue(files.listFiles().isEmpty())
            assertNoPartialFiles()
        }

    private fun begin(size: Long): DesktopWorkspaceUploadBegin =
        DesktopWorkspaceUploadBegin
            .newBuilder()
            .setDirectory("imports")
            .setName("fixture.bin")
            .setSizeBytes(size)
            .build()

    private fun chunk(
        session: String,
        offset: Long,
        bytes: ByteArray,
    ): DesktopWorkspaceUploadChunk =
        DesktopWorkspaceUploadChunk
            .newBuilder()
            .setSessionId(session)
            .setOffset(offset)
            .setContents(ByteString.copyFrom(bytes))
            .build()

    private fun assertNoPartialFiles() {
        Files.walk(root).use { paths -> assertTrue(paths.noneMatch { it.fileName.toString().endsWith(".part") }) }
    }

    private fun withWorkspace(
        run: (DesktopWorkspaceFileServiceGrpc.DesktopWorkspaceFileServiceBlockingStub, WorkspaceFileService) -> Unit,
    ) {
        val scope = CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val uploads = ManagedWorkspaceUploadService(root, files, scope)
        val port = SpringWorkspaceFilePort(files, mockk(), WorkspaceFileActivityEventBus(), uploads)
        val name = InProcessServerBuilder.generateName()
        try {
            DannyGrpcServer(DannyGrpcSessionService(mockk()), name, listOf(GrpcDesktopWorkspaceFileService(port))).use {
                it.start()
                val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
                try {
                    run(DesktopWorkspaceFileServiceGrpc.newBlockingStub(channel), files)
                } finally {
                    channel.shutdownNow()
                }
            }
        } finally {
            scope.cancel()
            uploads.stop()
        }
    }
}
