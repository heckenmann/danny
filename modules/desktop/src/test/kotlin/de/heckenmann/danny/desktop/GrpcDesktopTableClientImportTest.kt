/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.v1.DesktopTableEntry
import de.heckenmann.danny.protocol.v1.DesktopTableImportConfirm
import de.heckenmann.danny.protocol.v1.DesktopTableImportGrantSource
import de.heckenmann.danny.protocol.v1.DesktopTableImportPreview
import de.heckenmann.danny.protocol.v1.DesktopTableImportSelectSheet
import de.heckenmann.danny.protocol.v1.DesktopTableImportUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAborted
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAck
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadTicket
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GrpcDesktopTableClientImportTest {
    @Test
    fun `preview sends bounded chunks and checksum but does not publish`() {
        val service = RecordingService()
        withClient(service) { client ->
            val bytes = ByteArray(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES + 13) { it.toByte() }
            val file = Files.createTempFile("table-import", ".table")
            try {
                Files.write(file, bytes)
                val preview = runBlocking { client.previewLocalTable(file) }
                assertEquals(listOf(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES, 13), service.chunks.map { it.contents.size() })
                assertEquals(listOf(0L, MAX_WORKSPACE_UPLOAD_CHUNK_BYTES.toLong()), service.chunks.map { it.offset })
                assertContentEquals(bytes, service.chunks.flatMap { it.contents.toByteArray().toList() }.toByteArray())
                assertContentEquals(MessageDigest.getInstance("SHA-256").digest(bytes), service.finish?.sha256?.toByteArray())
                assertEquals(0, service.confirmations)
                assertEquals(listOf("Name"), preview.headers)
                assertEquals("new-id", client.confirmTableImport(preview.id, "Copy").id)
                assertEquals(1, service.confirmations)
            } finally {
                Files.deleteIfExists(file)
            }
        }
    }

    @Test
    fun `incorrect acknowledgement aborts staging and does not request preview`() {
        val service = RecordingService(wrongOffset = true)
        withClient(service) { client ->
            val file = Files.createTempFile("table-import", ".table")
            try {
                Files.write(file, byteArrayOf(1, 2, 3))
                assertFailsWith<IllegalStateException> { runBlocking { client.previewLocalTable(file) } }
                assertEquals("upload", service.aborted)
                assertEquals(null, service.finish)
                assertEquals(0, service.confirmations)
            } finally {
                Files.deleteIfExists(file)
            }
        }
    }

    @Test
    fun `sheet selection maps the returned lease worksheet names and warnings`() {
        withClient(RecordingService()) { client ->
            val selected = client.selectTableImportSheet("old-preview", "Second")
            assertEquals("new-preview", selected.id)
            assertEquals(listOf("First", "Second"), selected.sheets)
            assertEquals("Second", selected.selectedSheet)
            assertEquals(listOf("Stored values only"), selected.warnings)
        }
    }

    @Test
    fun `granted preview sends the grant and relative file without uploads or confirmation`() {
        val service = RecordingService()
        withClient(service) { client ->
            val preview = client.previewGrantedTable("grant-1", "reports/table.ods")
            assertEquals("grant-1", service.granted?.grantId)
            assertEquals("reports/table.ods", service.granted?.relativePath)
            assertEquals("grant-preview", preview.id)
            assertEquals(emptyList(), service.chunks)
            assertEquals(0, service.confirmations)
        }
    }

    private fun withClient(
        service: RecordingService,
        test: (GrpcDesktopTableClient) -> Unit,
    ) {
        val name = InProcessServerBuilder.generateName()
        val server =
            InProcessServerBuilder
                .forName(name)
                .directExecutor()
                .addService(service)
                .build()
                .start()
        val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
        try {
            test(GrpcDesktopTableClient(channel))
        } finally {
            channel.shutdownNow()
            server.shutdownNow()
        }
    }

    private class RecordingService(
        private val wrongOffset: Boolean = false,
    ) : DesktopTableServiceGrpc.DesktopTableServiceImplBase() {
        val chunks = mutableListOf<DesktopWorkspaceUploadChunk>()
        var finish: DesktopWorkspaceUploadFinish? = null
        var aborted: String? = null
        var confirmations = 0
        var granted: DesktopTableImportGrantSource? = null

        override fun previewGrantedTableImport(
            request: DesktopTableImportGrantSource,
            observer: StreamObserver<DesktopTableImportPreview>,
        ) {
            granted = request
            observer.reply(DesktopTableImportPreview.newBuilder().setId("grant-preview").build())
        }

        override fun beginTableImportUpload(
            request: DesktopTableImportUploadBegin,
            observer: StreamObserver<DesktopWorkspaceUploadTicket>,
        ) = observer.reply(DesktopWorkspaceUploadTicket.newBuilder().setSessionId("upload").build())

        override fun appendTableImportUpload(
            request: DesktopWorkspaceUploadChunk,
            observer: StreamObserver<DesktopWorkspaceUploadAck>,
        ) {
            chunks.add(request)
            val offset = if (wrongOffset) 0L else request.offset + request.contents.size()
            observer.reply(DesktopWorkspaceUploadAck.newBuilder().setNextOffset(offset).build())
        }

        override fun finishTableImportUpload(
            request: DesktopWorkspaceUploadFinish,
            observer: StreamObserver<DesktopTableImportPreview>,
        ) {
            finish = request
            observer.reply(
                DesktopTableImportPreview
                    .newBuilder()
                    .setId("preview")
                    .addHeaders("Name")
                    .build(),
            )
        }

        override fun abortTableImportUpload(
            request: DesktopWorkspaceUploadAbort,
            observer: StreamObserver<DesktopWorkspaceUploadAborted>,
        ) {
            aborted = request.sessionId
            observer.reply(DesktopWorkspaceUploadAborted.getDefaultInstance())
        }

        override fun selectTableImportSheet(
            request: DesktopTableImportSelectSheet,
            observer: StreamObserver<DesktopTableImportPreview>,
        ) {
            assertEquals("old-preview", request.previewId)
            assertEquals("Second", request.sheetName)
            observer.reply(
                DesktopTableImportPreview
                    .newBuilder()
                    .setId("new-preview")
                    .addAllSheetNames(listOf("First", "Second"))
                    .setSelectedSheet("Second")
                    .addWarnings("Stored values only")
                    .build(),
            )
        }

        override fun confirmTableImport(
            request: DesktopTableImportConfirm,
            observer: StreamObserver<DesktopTableEntry>,
        ) {
            assertEquals("preview", request.previewId)
            assertEquals("Copy", request.name)
            confirmations++
            observer.reply(
                DesktopTableEntry
                    .newBuilder()
                    .setId("new-id")
                    .setFileName("Copy.table")
                    .build(),
            )
        }

        private fun <T> StreamObserver<T>.reply(value: T) {
            onNext(value)
            onCompleted()
        }
    }
}
