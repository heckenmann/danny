/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table
import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.v1.DesktopTableImportConfirm
import de.heckenmann.danny.protocol.v1.DesktopTableImportGrantSource
import de.heckenmann.danny.protocol.v1.DesktopTableImportSelectSheet
import de.heckenmann.danny.protocol.v1.DesktopTableImportUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import io.grpc.Status
import io.grpc.StatusRuntimeException
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Exercises ODS and XLSX import through the actual desktop RPC boundary. */
class GrpcDesktopSpreadsheetImportTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `workbook upload exposes sheet choices and warns before an explicit selected sheet write`() {
        withTableRpc(root) { rpc, _, tables ->
            val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
            val session = rpc.beginTableImportUpload(DesktopTableImportUploadBegin.newBuilder().setSizeBytes(bytes.size.toLong()).build())
            val chunk =
                DesktopWorkspaceUploadChunk
                    .newBuilder()
                    .setSessionId(session.sessionId)
                    .setContents(ByteString.copyFrom(bytes))
                    .build()
            assertEquals(bytes.size.toLong(), rpc.appendTableImportUpload(chunk).nextOffset)
            val finish =
                DesktopWorkspaceUploadFinish
                    .newBuilder()
                    .setSessionId(session.sessionId)
                    .setSha256(ByteString.copyFrom(MessageDigest.getInstance("SHA-256").digest(bytes)))
                    .build()
            val preview = rpc.finishTableImportUpload(finish)
            assertEquals(listOf("Inventory", "Reference"), preview.sheetNamesList)
            assertEquals("Inventory", preview.selectedSheet)
            assertTrue(preview.warningsList.any { it.contains("not calculated") })

            val select =
                DesktopTableImportSelectSheet
                    .newBuilder()
                    .setPreviewId(preview.id)
                    .setSheetName("Reference")
                    .build()
            val changed = rpc.selectTableImportSheet(select)
            assertNotEquals(preview.id, changed.id)
            assertEquals("Reference", changed.selectedSheet)
            assertEquals(listOf("Keep this sheet"), changed.rowsList.single().cellsList)
            val confirm = DesktopTableImportConfirm.newBuilder().setName("Sheet copy").setPreviewId(preview.id)
            assertFailsWith<StatusRuntimeException> { rpc.confirmTableImport(confirm.build()) }
            assertTrue(tables.list().isEmpty())
            val created = rpc.confirmTableImport(confirm.setPreviewId(changed.id).build())
            assertEquals(listOf(listOf("Keep this sheet")), tables.get(created.id).rows)
        }
    }

    @Test
    fun `managed workbook previews a private copy and rejects a changed source before publishing`() {
        withTableRpc(root) { rpc, files, tables ->
            val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
            // Even a misleading extension must not override workbook format detection.
            val record = files.createManagedFile("imports", "inventory.table", bytes, "application/octet-stream")
            val request = DesktopTableOpen.newBuilder().setId(record.id).build()
            val preview = rpc.previewManagedTableImport(request)
            assertEquals(listOf("Inventory", "Reference"), preview.sheetNamesList)
            val select =
                DesktopTableImportSelectSheet
                    .newBuilder()
                    .setPreviewId(preview.id)
                    .setSheetName("Reference")
                    .build()
            val selected = rpc.selectTableImportSheet(select)
            val path = files.resolveRangePath(record.id)
            assertTrue(bytes.contentEquals(Files.readAllBytes(path)))
            assertTrue(tables.list().isEmpty())

            val confirm = DesktopTableImportConfirm.newBuilder().setName("Workbook copy").setPreviewId(selected.id)
            val created = rpc.confirmTableImport(confirm.build())
            assertEquals(listOf(listOf("Keep this sheet")), tables.get(created.id).rows)
            assertTrue(bytes.contentEquals(Files.readAllBytes(path)))

            val stale = rpc.previewManagedTableImport(request)
            // Change the underlying bytes without changing the length of the managed file.
            Files.write(path, bytes.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() })
            val error =
                assertFailsWith<StatusRuntimeException> {
                    rpc.confirmTableImport(confirm.setPreviewId(stale.id).setName("Stale workbook").build())
                }
            assertEquals(Status.Code.ABORTED, error.status.code)
            assertEquals(listOf(created.id), tables.list().map { it.id })
        }
    }

    @Test
    fun `xlsx uses package contents and switches worksheets without writing the source`() {
        withTableRpc(root) { rpc, files, tables ->
            val bytes =
                ByteArrayOutputStream().use { output ->
                    XSSFWorkbook().use { workbook ->
                        workbook.createSheet("Totals").createRow(0).createCell(1).apply {
                            cellFormula = "1+2"
                            setCellValue(99.0)
                        }
                        workbook
                            .createSheet("Notes")
                            .createRow(1)
                            .createCell(0)
                            .setCellValue("Grüße")
                        workbook.write(output)
                    }
                    output.toByteArray()
                }
            val record = files.createManagedFile("imports", "book.ods", bytes, "application/octet-stream")
            val preview = rpc.previewManagedTableImport(DesktopTableOpen.newBuilder().setId(record.id).build())
            assertEquals(listOf("Totals", "Notes"), preview.sheetNamesList)
            assertEquals(listOf("", "99"), preview.rowsList.single().cellsList)
            assertTrue(preview.warningsList.any { it.contains("not calculated") })

            val choice = DesktopTableImportSelectSheet.newBuilder().setPreviewId(preview.id).setSheetName("Notes")
            val selected = rpc.selectTableImportSheet(choice.build())
            assertNotEquals(preview.id, selected.id)
            assertEquals(listOf(listOf(""), listOf("Grüße")), selected.rowsList.map { it.cellsList })
            assertTrue(tables.list().isEmpty())

            val confirm = DesktopTableImportConfirm.newBuilder().setName("Notes copy")
            assertFailsWith<StatusRuntimeException> { rpc.confirmTableImport(confirm.setPreviewId(preview.id).build()) }
            val created = rpc.confirmTableImport(confirm.setPreviewId(selected.id).build())
            assertEquals(listOf(listOf(""), listOf("Grüße")), tables.get(created.id).rows)
            assertTrue(bytes.contentEquals(Files.readAllBytes(files.resolveRangePath(record.id))))
        }
    }

    @Test
    fun `large first XLSX sheet cannot be confirmed but another worksheet can`() {
        checkOversizedSheet { it.createRow(128).createCell(0).setCellValue("Outside supported area") }
    }

    @Test
    fun `oversized converted row does not block the next sheet`() {
        checkOversizedSheet { sheet ->
            val row = sheet.createRow(0)
            repeat(33) { row.createCell(it).setCellValue("x".repeat(1024)) }
        }
    }

    @Test
    fun `oversized encoded document does not block the next sheet`() {
        checkOversizedSheet { sheet ->
            repeat(32) { index ->
                val row = sheet.createRow(index)
                repeat(24) { row.createCell(it).setCellValue("森".repeat(1024)) }
            }
        }
    }

    private fun checkOversizedSheet(populate: (org.apache.poi.ss.usermodel.Sheet) -> Unit) {
        withTableRpc(root) { rpc, files, tables ->
            val bytes =
                ByteArrayOutputStream().use { output ->
                    XSSFWorkbook().use { workbook ->
                        populate(workbook.createSheet("Large"))
                        workbook
                            .createSheet("Small")
                            .createRow(0)
                            .createCell(0)
                            .setCellValue("Fits")
                        workbook.write(output)
                    }
                    output.toByteArray()
                }
            val record = files.createManagedFile("imports", "book.xlsx", bytes, "application/octet-stream")
            val initial = rpc.previewManagedTableImport(DesktopTableOpen.newBuilder().setId(record.id).build())
            assertEquals(listOf("Large", "Small"), initial.sheetNamesList)
            assertTrue(!initial.hasSelectedSheet() && initial.rowsList.isEmpty())
            val confirm = DesktopTableImportConfirm.newBuilder().setPreviewId(initial.id).setName("Copy")
            assertFailsWith<StatusRuntimeException> { rpc.confirmTableImport(confirm.build()) }
            assertTrue(tables.list().isEmpty())

            val select = DesktopTableImportSelectSheet.newBuilder().setPreviewId(initial.id).setSheetName("Small")
            val selected = rpc.selectTableImportSheet(select.build())
            val created = rpc.confirmTableImport(confirm.setPreviewId(selected.id).build())
            assertEquals(listOf(listOf("Fits")), tables.get(created.id).rows)
        }
    }

    @Test
    fun `a real read only desktop grant imports a copy but revocation prevents further confirmation`() {
        withTableRpcAndGrants(root) { rpc, _, tables, grants, picker ->
            val shared = Files.createDirectory(root.resolve("shared"))
            val source = shared.resolve("Inventory.ods")
            val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
            Files.write(source, bytes)
            val mode = DirectoryAccessMode.READ_ONLY
            val grant = grants.addClientGrant(picker.prepareDirectoryGrant(shared.toString(), mode), "Shared", mode)
            val request =
                DesktopTableImportGrantSource
                    .newBuilder()
                    .setGrantId(grant.id)
                    .setRelativePath("Inventory.ods")
                    .build()
            assertFailsWith<StatusRuntimeException> {
                rpc.previewGrantedTableImport(request.toBuilder().setRelativePath(source.toString()).build())
            }
            assertFailsWith<StatusRuntimeException> {
                rpc.previewGrantedTableImport(request.toBuilder().setRelativePath("../Inventory.ods").build())
            }
            val preview = rpc.previewGrantedTableImport(request)
            assertEquals(listOf("Inventory", "Reference"), preview.sheetNamesList)
            assertTrue(tables.list().isEmpty())
            val confirm = DesktopTableImportConfirm.newBuilder().setPreviewId(preview.id).setName("Granted copy")
            val created = rpc.confirmTableImport(confirm.build())
            assertTrue(bytes.contentEquals(Files.readAllBytes(source)))

            val stale = rpc.previewGrantedTableImport(request)
            assertTrue(grants.removeGrant(grant.id))
            assertFailsWith<StatusRuntimeException> {
                rpc.confirmTableImport(confirm.setPreviewId(stale.id).setName("Revoked copy").build())
            }
            assertEquals(listOf(created.id), tables.list().map { it.id })
        }
    }
}
