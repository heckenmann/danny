/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.WorkspaceDirectoryDeletion
import de.heckenmann.danny.protocol.WorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopWorkspaceFileService
import io.grpc.StatusRuntimeException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks binary transfer and filesystem mutations through the same-process desktop endpoint. */
class GrpcDesktopWorkspaceFileClientTest {
    @Test
    fun `failed download retry reaches the server workspace port`() =
        runBlocking {
            val files = mockk<WorkspaceFilePort>()
            every { files.retryDownload("failed-download") } returns Unit

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices = listOf(GrpcDesktopWorkspaceFileService(files)),
            ).use { server ->
                server.start()
                LocalApplicationConnection(server.inProcessServerName()).use {
                    it.awaitReady()
                    it.application.workspaceFiles.retryDownload("failed-download")
                }
            }

            verify(exactly = 1) { files.retryDownload("failed-download") }
        }

    @Test
    fun `editor gRPC preserves Unicode revisions and a typed save conflict`() =
        runBlocking {
            val files = mockk<WorkspaceFilePort>()
            val loaded = WorkspaceEditorText(WorkspaceTextEditorFormat.MARKDOWN, "# Before 🙂", "a".repeat(64))
            val preview = loaded.copy(revision = null)
            val file = WorkspaceFile("id", "note.md", "note.md", "text/markdown", 11, "b".repeat(64), "date", "date")
            every { files.readEditorText("id") } returns loaded
            every { files.readEditorText("preview") } returns preview
            every { files.saveEditorText("id", "# After 🙂", checkNotNull(loaded.revision)) } returnsMany
                listOf(WorkspaceEditorSaveResult.Saved(file), WorkspaceEditorSaveResult.Conflict)

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices = listOf(GrpcDesktopWorkspaceFileService(files)),
            ).use { server ->
                server.start()
                LocalApplicationConnection(server.inProcessServerName()).use {
                    it.awaitReady()
                    val port = it.application.workspaceFiles
                    assertEquals(loaded, port.readEditorText("id"))
                    assertEquals(preview, port.readEditorText("preview"))
                    val revision = checkNotNull(loaded.revision)
                    assertEquals(WorkspaceEditorSaveResult.Saved(file), port.saveEditorText("id", "# After 🙂", revision))
                    assertEquals(WorkspaceEditorSaveResult.Conflict, port.saveEditorText("id", "# After 🙂", revision))
                }
            }
        }

    @Test
    fun `workspace read uses binary chunks and preserves a large offset over gRPC`() =
        runBlocking {
            val files = mockk<WorkspaceFilePort>()
            val offset = Int.MAX_VALUE.toLong() + 8
            val ticket = WorkspaceFileRead("ticket", offset + 3)
            val chunk = byteArrayOf(21, 22, 23)
            every { files.openFileRead("file-id") } returns ticket
            every { files.readFileRange("ticket", offset, 8) } returns chunk
            every { files.closeFileRead("ticket") } returns Unit

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices = listOf(GrpcDesktopWorkspaceFileService(files)),
            ).use { server ->
                server.start()
                LocalApplicationConnection(server.inProcessServerName()).use {
                    it.awaitReady()
                    val port = it.application.workspaceFiles
                    assertEquals(ticket, port.openFileRead("file-id"))
                    assertContentEquals(chunk, port.readFileRange(ticket.sessionId, offset, 8))
                    port.closeFileRead(ticket.sessionId)
                }
            }
            verify(exactly = 1) { files.closeFileRead("ticket") }
            verify(exactly = 0) { files.readBytes(any()) }
        }

    @Test
    fun `workspace upload round trips bounded binary chunks and long counts`() =
        runBlocking {
            val files = mockk<WorkspaceFilePort>()
            val offset = Int.MAX_VALUE.toLong() + 8
            val chunk = byteArrayOf(21, 22, 23)
            val checksum = ByteArray(32) { it.toByte() }
            val file =
                WorkspaceFile("fixture", "imports/large.bin", "large.bin", "application/octet-stream", offset + 3, "hash", "date", "date")
            every { files.beginFileUpload("imports", "large.bin", offset + 3) } returns "ticket"
            every { files.appendFileUpload("ticket", offset, any()) } answers {
                assertContentEquals(chunk, thirdArg())
                offset + chunk.size
            }
            every { files.finishFileUpload("ticket", any()) } answers {
                assertContentEquals(checksum, secondArg())
                file
            }
            every { files.abortFileUpload("cancel-ticket") } returns Unit

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices = listOf(GrpcDesktopWorkspaceFileService(files)),
            ).use { server ->
                server.start()
                LocalApplicationConnection(server.inProcessServerName()).use {
                    it.awaitReady()
                    val port = it.application.workspaceFiles
                    assertEquals("ticket", port.beginFileUpload("imports", "large.bin", offset + 3))
                    assertEquals(offset + 3, port.appendFileUpload("ticket", offset, chunk))
                    assertEquals(file, port.finishFileUpload("ticket", checksum))
                    port.abortFileUpload("cancel-ticket")
                }
            }
            verify(exactly = 1) { files.abortFileUpload("cancel-ticket") }
            verify(exactly = 0) { files.importFile(any(), any(), any()) }
        }

    @Test
    fun `workspace data above the network default limit does not fall back to a direct file port`() =
        runBlocking {
            val files = mockk<WorkspaceFilePort>()
            val bytes = ByteArray(5 * 1024 * 1024) { (it % 256).toByte() }
            val file =
                WorkspaceFile(
                    "fixture",
                    "directory/file.bin",
                    "file.bin",
                    "application/octet-stream",
                    bytes.size.toLong(),
                    "digest",
                    "date",
                    "date",
                )
            val removed = WorkspaceDirectoryDeletion("directory", true, 1, 1)
            val publish = CompletableFuture<() -> Unit>()
            val closed = CompletableFuture<Unit>()
            val received = CompletableFuture<Unit>()
            every { files.importFile("directory", "file.bin", any()) } answers {
                assertContentEquals(bytes, thirdArg())
                file
            }
            every { files.readBytes(file.relativePath) } returns bytes
            every { files.deleteDirectory("directory", true) } returns removed
            every { files.addListener(any()) } answers {
                publish.complete(firstArg())
                AutoCloseable { closed.complete(Unit) }
            }
            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopWorkspaceFileService(files),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val port = it.application.workspaceFiles
                        assertEquals(file, port.importFile("directory", "file.bin", bytes))
                        assertContentEquals(bytes, port.readBytes(file.relativePath))
                        assertEquals(removed, port.deleteDirectory("directory", recursive = true))
                        port.addListener { received.complete(Unit) }.use {
                            publish.get(3, TimeUnit.SECONDS)()
                            received.get(3, TimeUnit.SECONDS)
                        }
                        closed.get(3, TimeUnit.SECONDS)
                        port
                    }
                assertFailsWith<StatusRuntimeException> { ui.readBytes(file.relativePath) }
                assertFailsWith<StatusRuntimeException> { ui.deleteDirectory("directory", recursive = true) }
                verify(exactly = 1) { files.deleteDirectory("directory", true) }
            }
        }
}
