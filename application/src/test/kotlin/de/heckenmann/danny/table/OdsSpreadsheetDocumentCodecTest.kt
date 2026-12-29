/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.odftoolkit.odfdom.doc.OdfSpreadsheetDocument
import org.odftoolkit.odfdom.doc.table.OdfTable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OdsSpreadsheetDocumentCodecTest {
    @Test
    fun `creates a bounded spreadsheet and reads its literal cells`() {
        val source = table("Budget", listOf(listOf("item", "cost"), listOf("tea", "4")))

        val decoded = OdsSpreadsheetDocumentCodec.decode(OdsSpreadsheetDocumentCodec.create(source))

        assertEquals(2, decoded.table.columns.size)
        assertEquals(listOf(listOf("item", "cost"), listOf("tea", "4")), decoded.table.rows)
    }

    @Test
    fun `editing a literal cell retains formulas styles and other sheets`() {
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        val bytes =
            try {
                val sheet = document.spreadsheetTables.first()
                sheet.setTableName("Primary")
                sheet.getCellByPosition(0, 0).setStringValue("before")
                sheet.getCellByPosition(1, 0).setFormula("of:=1+1")
                sheet.getCellByPosition(2, 0).setCellBackgroundColor("#aabbcc")
                val other = OdfTable.newTable(document, 1, 1).setTableName("Other")
                other.getCellByPosition(0, 0).setStringValue("keep")
                save(document)
            } finally {
                document.close()
            }
        val snapshot = OdsSpreadsheetDocumentCodec.decode(bytes)
        val updatedRows =
            snapshot.table.rows.mapIndexed { row, values ->
                if (row ==
                    0
                ) {
                    values.toMutableList().apply { this[0] = "after" }
                } else {
                    values
                }
            }
        val updated = snapshot.table.copy(rows = updatedRows)

        val saved =
            OdfSpreadsheetDocument.loadDocument(
                ByteArrayInputStream(OdsSpreadsheetDocumentCodec.replaceCells(bytes, snapshot, updated)),
            )
        try {
            val sheet = saved.spreadsheetTables.first()
            assertEquals("after", sheet.getCellByPosition(0, 0).stringValue)
            assertEquals("of:=1+1", sheet.getCellByPosition(1, 0).formula)
            assertFalse(sheet.getCellByPosition(2, 0).styleName.isNullOrBlank())
            assertEquals("Other", saved.spreadsheetTables[1].tableName)
            assertEquals("keep", saved.spreadsheetTables[1].getCellByPosition(0, 0).stringValue)
        } finally {
            saved.close()
        }
    }

    @Test
    fun `LibreOffice workbook fixture retains formulas merged ranges styles and other sheets`() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/ods/ods-libreoffice-fixture.ods")).use { it.readBytes() }
        val snapshot = OdsSpreadsheetDocumentCodec.decode(bytes)
        assertEquals("Data", snapshot.sheetName)
        assertEquals("Before", snapshot.table.rows[0][0])
        assertEquals(true, WorkspaceTableCellPosition(0, 1) in snapshot.readOnlyCells)
        assertEquals(true, WorkspaceTableCellPosition(0, 3) in snapshot.readOnlyCells)
        val updated =
            snapshot.table.copy(
                rows =
                    snapshot.table.rows.mapIndexed { index, row ->
                        if (index ==
                            0
                        ) {
                            row.toMutableList().apply { this[0] = "After" }
                        } else {
                            row
                        }
                    },
            )

        val saved =
            OdfSpreadsheetDocument.loadDocument(
                ByteArrayInputStream(OdsSpreadsheetDocumentCodec.replaceCells(bytes, snapshot, updated)),
            )
        try {
            val sheet = saved.spreadsheetTables.first()
            assertEquals("After", sheet.getCellByPosition(0, 0).stringValue)
            assertEquals("of:=1+1", sheet.getCellByPosition(1, 0).formula)
            assertTrue(sheet.getCellByPosition(2, 0).cellBackgroundColorString.equals("#aabbcc", ignoreCase = true))
            assertEquals(2, sheet.getCellByPosition(3, 0).ownerTableCell.columnIndex)
            assertEquals("Other", saved.spreadsheetTables[1].tableName)
            assertEquals("Keep", saved.spreadsheetTables[1].getCellByPosition(0, 0).stringValue)
        } finally {
            saved.close()
        }
    }

    @Test
    fun `rejects changing a formula cell without touching the source package`() {
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        val bytes =
            try {
                document.spreadsheetTables
                    .first()
                    .getCellByPosition(0, 0)
                    .setFormula("of:=1+1")
                save(document)
            } finally {
                document.close()
            }
        val snapshot = OdsSpreadsheetDocumentCodec.decode(bytes)
        assertEquals(
            setOf(
                de.heckenmann.danny.protocol
                    .WorkspaceTableCellPosition(0, 0),
            ),
            snapshot.readOnlyCells,
        )
        val changed =
            snapshot.table.copy(
                rows =
                    snapshot.table.rows.mapIndexed { index, row ->
                        if (index ==
                            0
                        ) {
                            row.toMutableList().apply { this[0] = "3" }
                        } else {
                            row
                        }
                    },
            )

        val failure =
            assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.replaceCells(bytes, snapshot, changed) }

        assertEquals("Formula cells cannot be edited in the Tables panel; the original formula was preserved.", failure.message)
        val reopened = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            assertEquals(
                "of:=1+1",
                reopened.spreadsheetTables
                    .first()
                    .getCellByPosition(0, 0)
                    .formula,
            )
        } finally {
            reopened.close()
        }
    }

    @Test
    fun `rejects repeated rows before ODFDOM row count can wrap into the allowed limit`() {
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        val bytes =
            try {
                val sheet = document.spreadsheetTables.first()
                sheet.getCellByPosition(0, 0).setStringValue("first")
                sheet.getCellByPosition(0, 1).setStringValue("second")
                sheet.getCellByPosition(0, 2).setStringValue("third")
                val rows = sheet.odfElement.getElementsByTagNameNS(ODF_TABLE_NAMESPACE, "table-row")
                assertEquals(3, rows.length)
                listOf("2147483647", "2147483647", "10000").forEachIndexed { index, repeated ->
                    (rows.item(index) as org.w3c.dom.Element).setAttributeNS(
                        ODF_TABLE_NAMESPACE,
                        "table:number-rows-repeated",
                        repeated,
                    )
                }
                save(document)
            } finally {
                document.close()
            }

        val unsafeDocument = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            assertEquals(9_998, unsafeDocument.spreadsheetTables.first().rowCount)
        } finally {
            unsafeDocument.close()
        }

        val failure = assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.decode(bytes) }

        assertEquals("The selected worksheet exceeds the Tables panel limit of 10000 rows.", failure.message)
    }

    @Test
    fun `rejects repeated columns before ODFDOM column count can wrap into the allowed limit`() {
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        val bytes =
            try {
                val sheet = document.spreadsheetTables.first()
                repeat(3) { column -> sheet.getCellByPosition(column, 0).setStringValue("column $column") }
                val columns = sheet.odfElement.getElementsByTagNameNS(ODF_TABLE_NAMESPACE, "table-column")
                assertEquals(3, columns.length)
                listOf("2147483647", "2147483647", "130").forEachIndexed { index, repeated ->
                    (columns.item(index) as org.w3c.dom.Element).setAttributeNS(
                        ODF_TABLE_NAMESPACE,
                        "table:number-columns-repeated",
                        repeated,
                    )
                }
                save(document)
            } finally {
                document.close()
            }

        val unsafeDocument = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            assertEquals(128, unsafeDocument.spreadsheetTables.first().columnCount)
        } finally {
            unsafeDocument.close()
        }

        val failure = assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.decode(bytes) }

        assertEquals("The selected worksheet exceeds the Tables panel limit of 128 columns.", failure.message)
    }

    @Test
    fun `rejects malformed ODS packages before opening them`() {
        val malformed = zip("mimetype" to "application/vnd.oasis.opendocument.spreadsheet", "content.xml" to "<broken>")

        assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.decode(malformed) }
    }

    @Test
    fun `rejects a workbook whose XML requests an external entity`() {
        val hostile =
            zip(
                "mimetype" to "application/vnd.oasis.opendocument.spreadsheet",
                "content.xml" to
                    "<!DOCTYPE spreadsheet [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><office:document-content xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\"><office:body>&xxe;</office:body></office:document-content>",
                "META-INF/manifest.xml" to "<manifest xmlns=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"/>",
            )

        assertThrows(Exception::class.java) { OdsSpreadsheetDocumentCodec.decode(hostile) }
    }

    @Test
    fun `rejects an ODS source larger than the compressed file limit`() {
        val oversized = ByteArray(OdsSpreadsheetDocumentCodec.MAX_COMPRESSED_BYTES + 1)

        val failure = assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.decode(oversized) }

        assertEquals("ODS document exceeds its file-size limit.", failure.message)
    }

    @Test
    fun `rejects an ODS archive that expands beyond the decompressed size limit`() {
        val bomb = compressedArchive(OdsSpreadsheetDocumentCodec.MAX_UNCOMPRESSED_BYTES.toLong() + 1)

        val failure = assertThrows(IllegalArgumentException::class.java) { OdsSpreadsheetDocumentCodec.decode(bomb) }

        assertEquals("ODS document expands beyond its uncompressed size limit.", failure.message)
    }

    private fun table(
        name: String,
        rows: List<List<String>>,
    ) = TableDocument(name, rows.first().indices.map { TableColumn("Column ${it + 1}") }, rows)

    private fun save(document: OdfSpreadsheetDocument): ByteArray =
        ByteArrayOutputStream().use { output ->
            document.save(output)
            output.toByteArray()
        }

    private fun zip(vararg entries: Pair<String, String>): ByteArray =
        ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                entries.forEach { (name, value) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(value.encodeToByteArray())
                    zip.closeEntry()
                }
            }
            output.toByteArray()
        }

    private fun compressedArchive(expandedBytes: Long): ByteArray =
        ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                val mime = "application/vnd.oasis.opendocument.spreadsheet".encodeToByteArray()
                val crc =
                    java.util.zip
                        .CRC32()
                        .apply { update(mime) }
                zip.putNextEntry(
                    ZipEntry("mimetype").apply {
                        method = ZipEntry.STORED
                        size = mime.size.toLong()
                        compressedSize =
                            mime.size.toLong()
                        this.crc = crc.value
                    },
                )
                zip.write(mime)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("content.xml"))
                val chunk = ByteArray(8 * 1024)
                var remaining = expandedBytes
                while (remaining > 0) {
                    val count = minOf(chunk.size.toLong(), remaining).toInt()
                    zip.write(chunk, 0, count)
                    remaining -= count
                }
                zip.closeEntry()
            }
            output.toByteArray()
        }

    private companion object {
        const val ODF_TABLE_NAMESPACE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    }
}
