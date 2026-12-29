/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableContent
import de.heckenmann.danny.protocol.v1.DesktopTableDelete
import de.heckenmann.danny.protocol.v1.DesktopTableExport
import de.heckenmann.danny.protocol.v1.DesktopTableExportFormat
import de.heckenmann.danny.protocol.v1.DesktopTableFormat
import de.heckenmann.danny.protocol.v1.DesktopTableListRequest
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopTableSnapshot
import de.heckenmann.danny.server.GrpcDesktopTableService
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Exercises the actual desktop RPC boundary against the filesystem and managed metadata. */
class GrpcDesktopTableServiceTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `desktop save cannot erase a model edit made since opening`() {
        withTableRpc { rpc, files, tables ->
            val draft = deskDraft("before")
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(draft).build())
            assertEquals(
                created.id,
                rpc
                    .listTables(DesktopTableListRequest.getDefaultInstance())
                    .entriesList
                    .single()
                    .id,
            )
            val open = DesktopTableOpen.newBuilder().setId(created.id).build()
            assertEquals(created, rpc.openTable(open))

            val saved =
                rpc.saveTable(
                    DesktopTableSave
                        .newBuilder()
                        .setId(created.id)
                        .setExpectedRevision(created.revision)
                        .setContent(deskDraft("desktop"))
                        .build(),
                )
            assertNotEquals(created.revision, saved.revision)
            assertEquals(listOf(listOf("desktop")), tables.get(created.id).rows)
            // A model edit and desktop draft must contend on the same revision, not separate caches.
            tables.update(created.id, saved.revision, listOf(WorkspaceTableCellInput(0, 0, "model")))
            val conflict =
                assertFailsWith<StatusRuntimeException> {
                    rpc.saveTable(
                        DesktopTableSave
                            .newBuilder()
                            .setId(created.id)
                            .setExpectedRevision(saved.revision)
                            .setContent(deskDraft("stale"))
                            .build(),
                    )
                }
            assertEquals(Status.Code.ABORTED, conflict.status.code)
            assertEquals(
                listOf("model"),
                rpc
                    .openTable(open)
                    .content.rowsList
                    .single()
                    .cellsList,
            )

            val current = verifyExactRevisionExport(rpc, files, open, saved)
            verifyExactRevisionDeletion(rpc, files, saved, current)
        }
    }

    @Test
    fun `desktop can create edit and revision guard an ODS workbook`() {
        withTableRpc { rpc, files, tables ->
            val created = rpc.saveTable(DesktopTableSave.newBuilder().setContent(odsDraft("before")).build())
            assertTrue(created.id.isNotBlank())
            assertTrue(
                rpc
                    .listTables(DesktopTableListRequest.getDefaultInstance())
                    .entriesList
                    .single()
                    .fileName
                    .endsWith(".ods"),
            )
            assertEquals(DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS, created.content.format)
            assertEquals(
                "before",
                created.content.rowsList
                    .single()
                    .cellsList
                    .single(),
            )

            val updated =
                rpc.saveTable(
                    DesktopTableSave
                        .newBuilder()
                        .setId(created.id)
                        .setExpectedRevision(created.revision)
                        .setContent(odsDraft("after"))
                        .build(),
                )
            assertNotEquals(created.revision, updated.revision)
            assertEquals(DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS, updated.content.format)
            assertEquals(
                "after",
                tables
                    .get(created.id)
                    .rows
                    .single()
                    .single(),
            )
            assertEquals("application/vnd.oasis.opendocument.spreadsheet", files.requireFile(created.id, null).mimeType)

            assertStaleOdsSaveRejected(rpc, created)
            assertEquals(
                "after",
                rpc
                    .openTable(DesktopTableOpen.newBuilder().setId(created.id).build())
                    .content.rowsList
                    .single()
                    .cellsList
                    .single(),
            )
        }
    }

    @Test
    fun `desktop opens a LibreOffice workbook with protected formula and merged cells`() {
        withTableRpc { rpc, files, _ ->
            val fixture = checkNotNull(javaClass.getResourceAsStream("/ods/ods-libreoffice-fixture.ods")).use { it.readBytes() }
            val record = files.importFile("tables", "interop.ods", fixture)

            val opened = rpc.openTable(DesktopTableOpen.newBuilder().setId(record.id).build())

            assertEquals(DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS, opened.content.format)
            assertTrue(opened.content.readOnlyCellsList.any { it.row == 0 && it.column == 1 })
            assertTrue(opened.content.readOnlyCellsList.any { it.row == 0 && it.column == 3 })
            assertEquals(
                "Before",
                opened.content.rowsList
                    .first()
                    .cellsList
                    .first(),
            )
        }
    }

    private fun withTableRpc(
        exercise: (DesktopTableServiceGrpc.DesktopTableServiceBlockingStub, WorkspaceFileService, WorkspaceTableService) -> Unit,
    ) {
        val databasePath = root.resolve("tables.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { database ->
            val files = WorkspaceFileService(database.workspaceFileStore, databasePath)
            val tables = WorkspaceTableService(files)
            val address = InProcessServerBuilder.generateName()
            val server =
                InProcessServerBuilder
                    .forName(
                        address,
                    ).directExecutor()
                    .addService(GrpcDesktopTableService(tables))
                    .build()
                    .start()
            val channel = InProcessChannelBuilder.forName(address).directExecutor().build()
            try {
                val rpc = DesktopTableServiceGrpc.newBlockingStub(channel).withDeadlineAfter(10, TimeUnit.SECONDS)
                exercise(rpc, files, tables)
            } finally {
                channel.shutdownNow()
                server.shutdownNow()
            }
        }
    }

    private fun assertStaleOdsSaveRejected(
        rpc: DesktopTableServiceGrpc.DesktopTableServiceBlockingStub,
        created: DesktopTableSnapshot,
    ) {
        val stale =
            assertFailsWith<StatusRuntimeException> {
                rpc.saveTable(
                    DesktopTableSave
                        .newBuilder()
                        .setId(created.id)
                        .setExpectedRevision(created.revision)
                        .setContent(odsDraft("stale"))
                        .build(),
                )
            }
        assertEquals(Status.Code.ABORTED, stale.status.code)
    }

    private fun verifyExactRevisionExport(
        rpc: DesktopTableServiceGrpc.DesktopTableServiceBlockingStub,
        files: WorkspaceFileService,
        open: DesktopTableOpen,
        saved: DesktopTableSnapshot,
    ): DesktopTableSnapshot {
        // Exercise exact-revision export and verify that both formats arrive as distinct managed files.
        val csvRequest =
            DesktopTableExport
                .newBuilder()
                .setId(saved.id)
                .setExpectedRevision(saved.revision)
                .setFormat(DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_CSV)
                .build()
        val filesBefore = files.listFiles().size
        val stale = assertFailsWith<StatusRuntimeException> { rpc.exportTable(csvRequest) }
        assertEquals(Status.Code.ABORTED, stale.status.code)
        assertEquals(filesBefore, files.listFiles().size)

        val latest = rpc.openTable(open)
        val csv = csvRequest.toBuilder().setExpectedRevision(latest.revision).build()
        val first = rpc.exportTable(csv)
        val second = rpc.exportTable(csv)
        assertNotEquals(first.id, second.id)
        assertNotEquals(first.relativePath, second.relativePath)
        assertTrue(first.relativePath.startsWith("exports/") && first.relativePath.endsWith(".csv"))
        assertEquals("\"Task\"\r\n\"model\"\r\n", files.readBytes(files.requireFile(first.id, null), 4096).decodeToString())
        assertEquals(
            files.readBytes(files.requireFile(first.id, null), 4096).decodeToString(),
            files.readBytes(files.requireFile(second.id, null), 4096).decodeToString(),
        )

        val markdown =
            rpc.exportTable(
                csv.toBuilder().setFormat(DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_MARKDOWN).build(),
            )
        assertTrue(markdown.relativePath.startsWith("exports/") && markdown.relativePath.endsWith(".md"))
        assertEquals("| Task |\n| --- |\n| model |\n", files.readBytes(files.requireFile(markdown.id, null), 4096).decodeToString())
        assertEquals(latest, rpc.openTable(open))
        assertEquals(
            saved.id,
            rpc
                .listTables(DesktopTableListRequest.getDefaultInstance())
                .entriesList
                .single()
                .id,
        )
        return latest
    }

    private fun verifyExactRevisionDeletion(
        rpc: DesktopTableServiceGrpc.DesktopTableServiceBlockingStub,
        files: WorkspaceFileService,
        saved: DesktopTableSnapshot,
        latest: DesktopTableSnapshot,
    ) {
        val open = DesktopTableOpen.newBuilder().setId(saved.id).build()
        // A desktop confirmation for an older revision cannot delete the newer model edit.
        val oldDelete =
            DesktopTableDelete
                .newBuilder()
                .setId(saved.id)
                .setExpectedRevision(saved.revision)
                .build()
        val deleteConflict = assertFailsWith<StatusRuntimeException> { rpc.deleteTable(oldDelete) }
        assertEquals(Status.Code.ABORTED, deleteConflict.status.code)
        assertEquals(latest, rpc.openTable(open))

        rpc.deleteTable(oldDelete.toBuilder().setExpectedRevision(latest.revision).build())
        assertTrue(rpc.listTables(DesktopTableListRequest.getDefaultInstance()).entriesList.isEmpty())
        assertEquals(3, files.listFiles().size)
    }

    private fun deskDraft(value: String): DesktopTableContent =
        DesktopTableContent
            .newBuilder()
            .setName("Plan")
            .addColumns(DesktopTableColumn.newBuilder().setName("Task"))
            .addRows(DesktopTableRow.newBuilder().addCells(value))
            .build()

    private fun odsDraft(value: String): DesktopTableContent =
        DesktopTableContent
            .newBuilder()
            .setName("Budget")
            .setFormat(DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS)
            .addColumns(DesktopTableColumn.newBuilder().setName("A"))
            .addRows(DesktopTableRow.newBuilder().addCells(value))
            .build()
}
