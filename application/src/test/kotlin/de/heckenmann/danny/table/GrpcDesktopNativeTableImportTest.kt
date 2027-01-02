/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table
import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.v1.DesktopTableImportCancel
import de.heckenmann.danny.protocol.v1.DesktopTableImportConfirm
import de.heckenmann.danny.protocol.v1.DesktopTableImportUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import io.grpc.Status
import io.grpc.StatusRuntimeException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Exercises staged bytes and native import leases through the actual desktop RPC boundary. */
class GrpcDesktopNativeTableImportTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `desktop preview is read only and confirmation never replaces the source`() {
        withTableRpc(root) { rpc, _, tables ->
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(deskDraft("source")).build())
            val open = DesktopTableOpen.newBuilder().setId(created.id).build()
            val preview = rpc.previewManagedTableImport(open)
            assertEquals(1, preview.rowCount)
            assertEquals(listOf("source"), preview.rowsList.single().cellsList)
            assertEquals(listOf(created.id), tables.list().map { it.id })

            val confirm =
                DesktopTableImportConfirm
                    .newBuilder()
                    .setPreviewId(preview.id)
                    .setName(created.content.name)
                    .build()
            val imported = rpc.confirmTableImport(confirm)
            assertEquals("Plan-1.table", imported.fileName)
            assertNotEquals(created.id, imported.id)
            assertEquals(tables.get(created.id), tables.get(imported.id))
            assertEquals(created, rpc.openTable(open))
            assertFailsWith<StatusRuntimeException> { rpc.confirmTableImport(confirm) }
            assertEquals(setOf(created.id, imported.id), tables.list().map { it.id }.toSet())
        }
    }

    @Test
    fun `desktop cancellation and stale source reject confirmation without a write`() {
        withTableRpc(root) { rpc, _, tables ->
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(deskDraft("before")).build())
            val open = DesktopTableOpen.newBuilder().setId(created.id).build()
            val cancelled = rpc.previewManagedTableImport(open)
            rpc.cancelTableImport(DesktopTableImportCancel.newBuilder().setPreviewId(cancelled.id).build())
            val confirm =
                DesktopTableImportConfirm
                    .newBuilder()
                    .setPreviewId(cancelled.id)
                    .setName("Copy")
                    .build()
            assertFailsWith<StatusRuntimeException> { rpc.confirmTableImport(confirm) }

            val stale = rpc.previewManagedTableImport(open)
            tables.update(created.id, created.revision, listOf(WorkspaceTableCellInput(0, 0, "new")))
            val failure =
                assertFailsWith<StatusRuntimeException> {
                    rpc.confirmTableImport(confirm.toBuilder().setPreviewId(stale.id).build())
                }
            assertEquals(Status.Code.ABORTED, failure.status.code)
            assertEquals(listOf(created.id), tables.list().map { it.id })
        }
    }

    @Test
    fun `native upload needs verified bytes and stays private until confirmation`() {
        withTableRpc(root) { rpc, _, tables ->
            val source = TableDocument("Local file", listOf(TableColumn("Label")), listOf(listOf("Grüße")))
            val bytes = TableDocumentCodec.encode(source)
            val begin = DesktopTableImportUploadBegin.newBuilder().setSizeBytes(bytes.size.toLong()).build()
            val ticket = rpc.beginTableImportUpload(begin)
            val chunk = DesktopWorkspaceUploadChunk.newBuilder().setSessionId(ticket.sessionId).setContents(ByteString.copyFrom(bytes))
            assertEquals(bytes.size.toLong(), rpc.appendTableImportUpload(chunk.build()).nextOffset)

            val finish = DesktopWorkspaceUploadFinish.newBuilder().setSessionId(ticket.sessionId)
            assertFailsWith<StatusRuntimeException> { rpc.finishTableImportUpload(finish.build()) }
            assertFailsWith<StatusRuntimeException> {
                rpc.finishTableImportUpload(finish.setSha256(ByteString.copyFrom(ByteArray(32))).build())
            }
            assertTrue(tables.list().isEmpty())

            val next = rpc.beginTableImportUpload(begin)
            rpc.appendTableImportUpload(chunk.setSessionId(next.sessionId).build())
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val verified = finish.setSessionId(next.sessionId).setSha256(ByteString.copyFrom(digest)).build()
            val preview = rpc.finishTableImportUpload(verified)
            assertEquals(listOf("Grüße"), preview.rowsList.single().cellsList)
            assertTrue(tables.list().isEmpty())

            val cancelled = rpc.beginTableImportUpload(begin)
            rpc.abortTableImportUpload(DesktopWorkspaceUploadAbort.newBuilder().setSessionId(cancelled.sessionId).build())
            assertFailsWith<StatusRuntimeException> {
                rpc.appendTableImportUpload(chunk.setSessionId(cancelled.sessionId).build())
            }
            val confirm =
                DesktopTableImportConfirm
                    .newBuilder()
                    .setPreviewId(preview.id)
                    .setName("Imported")
                    .build()
            val created = rpc.confirmTableImport(confirm)
            assertEquals(source.copy(name = "Imported"), tables.get(created.id))
        }
    }

    @Test
    fun `ordinary workspace table filenames do not replace content validation or source availability`() {
        withTableRpc(root) { rpc, files, tables ->
            val native = TableDocument("Source", listOf(TableColumn("Label")), listOf(listOf("Grüße")))
            val bytes = TableDocumentCodec.encode(native)
            val record = files.createManagedFile("documents", "native.table", bytes, "application/octet-stream")
            val request = DesktopTableOpen.newBuilder().setId(record.id).build()
            val preview = rpc.previewManagedTableImport(request)
            assertEquals(listOf("Grüße"), preview.rowsList.single().cellsList)
            assertTrue(tables.list().isEmpty())

            val corrupt = files.createManagedFile("documents", "corrupt.table", "not a table".toByteArray(), "application/octet-stream")
            assertFailsWith<StatusRuntimeException> {
                rpc.previewManagedTableImport(request.toBuilder().setId(corrupt.id).build())
            }

            assertTrue(files.deleteFile(record.id))
            assertFailsWith<StatusRuntimeException> {
                rpc.confirmTableImport(
                    DesktopTableImportConfirm
                        .newBuilder()
                        .setName("Missing source")
                        .setPreviewId(preview.id)
                        .build(),
                )
            }
            assertTrue(tables.list().isEmpty())
        }
    }
}
