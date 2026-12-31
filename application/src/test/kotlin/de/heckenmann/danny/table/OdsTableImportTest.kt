/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import org.odftoolkit.odfdom.doc.OdfSpreadsheetDocument
import org.odftoolkit.odfdom.doc.table.OdfTable
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OdsTableImportTest {
    @Test
    fun `native editor cannot silently omit extra populated columns`() {
        val bytes =
            workbook { document ->
                val sheet = document.spreadsheetTables.first()
                sheet.getCellByPosition(0, 0).setStringValue("First")
                sheet.getCellByPosition(3, 0).setStringValue("Last")
                val table = sheet.odfElement
                // Keep a populated fourth cell, but declare only a single column.
                val columns = table.getElementsByTagNameNS(ODF_TABLE_NAMESPACE, "table-column")
                while (columns.length > 1) table.removeChild(columns.item(1))
                (columns.item(0) as Element).setAttributeNS(ODF_TABLE_NAMESPACE, "table:number-columns-repeated", "1")
            }
        assertEquals("Last", OdsTableImport.read(bytes, null).table.rows[0][3])
        val failure = assertFailsWith<IllegalArgumentException> { OdsSpreadsheetDocumentCodec.decode(bytes) }
        assertTrue(failure.message.orEmpty().contains("declared columns"))
    }

    @Test
    fun `covered cells occupy the merged span only once`() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/ods/ods-libreoffice-fixture.ods")).use { it.readBytes() }
        assertEquals(
            4,
            OdsTableImport
                .read(bytes, "Data")
                .table.columns.size,
        )
    }

    @Test
    fun `Calc workbook switches sheets and retains the actual cached formula without evaluating`() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/fixtures/ods/inventory.ods")).use { it.readBytes() }
        val inventory = OdsTableImport.read(bytes, null)
        assertEquals(listOf("Inventory", "Reference"), inventory.sheets)
        assertEquals("14", inventory.table.rows[1][2])
        assertTrue(inventory.warnings.any { it.contains("not calculated") })
        val reference = OdsTableImport.read(bytes, "Reference")
        assertEquals(listOf(listOf("Keep this sheet")), reference.table.rows)
        assertFailsWith<IllegalArgumentException> { OdsTableImport.read(bytes, "Missing") }
    }

    @Test
    fun `retains leading blanks Unicode spaces and cached typed values`() {
        val ods =
            workbook { document ->
                val sheet = document.spreadsheetTables.first()
                sheet.getCellByPosition(1, 2).setStringValue("Grün  森")
                sheet.getCellByPosition(2, 2).setBooleanValue(true)
            }
        assertEquals(
            listOf(listOf("", "", ""), listOf("", "", ""), listOf("", "Grün  森", "true")),
            OdsTableImport.read(ods, null).table.rows,
        )
    }

    @Test
    fun `rejects actual cropped data rather than importing a misleading subset`() {
        val rows =
            workbook {
                it.spreadsheetTables
                    .first()
                    .getCellByPosition(0, 128)
                    .setStringValue("value")
            }
        val columns =
            workbook {
                it.spreadsheetTables
                    .first()
                    .getCellByPosition(64, 0)
                    .setStringValue("value")
            }
        val longValue =
            workbook {
                it.spreadsheetTables
                    .first()
                    .getCellByPosition(0, 0)
                    .setStringValue("x".repeat(1025))
            }
        listOf(rows, columns, longValue).forEach {
            assertFailsWith<IllegalArgumentException> { OdsTableImport.read(it, null) }
        }
        assertFailsWith<IllegalArgumentException> { OdsTableImport.read("not a workbook".toByteArray(), null) }
    }

    @Test
    fun `oversized first ODS sheet still allows a different worksheet to be selected`() {
        val bytes =
            workbook { document ->
                val first = document.spreadsheetTables.first().setTableName("Sheet")
                first.getCellByPosition(0, 0).setStringValue("too large")
                val row = first.odfElement.getElementsByTagNameNS(ODF_TABLE_NAMESPACE, "table-row").item(0) as Element
                row.setAttributeNS(ODF_TABLE_NAMESPACE, "table:number-rows-repeated", "129")
                val second = OdfTable.newTable(document, 1, 1).setTableName("Second")
                second.getCellByPosition(0, 0).setStringValue("value")
            }
        val previews = TableImportPreviews()
        val picker = previews.openWorkbook("viewer", bytes) {}
        val initial = previews.inspect("viewer", picker)
        assertEquals(listOf("Sheet", "Second"), initial.sheets?.names)
        assertEquals(null, initial.sheets?.selected)
        assertTrue(initial.cells.isEmpty())
        assertFailsWith<IllegalArgumentException> { previews.confirm("viewer", picker, "No copy") { it } }
        assertFailsWith<IllegalArgumentException> { previews.selectSheet("viewer", picker, "Sheet") }
        val selection = previews.selectSheet("viewer", picker, "Second")
        assertEquals(listOf(listOf("value")), previews.confirm("viewer", selection, "Copy") { it }.rows)
    }

    @Test
    fun `grouped rows never silently remove the middle of a sheet`() {
        for (container in listOf("table-row-group", "table-rows")) {
            val bytes =
                workbook { document ->
                    val sheet = document.spreadsheetTables.first()
                    repeat(3) { sheet.getCellByPosition(0, it).setStringValue("row $it") }
                    val table = sheet.odfElement
                    val middle = table.getElementsByTagNameNS(ODF_TABLE_NAMESPACE, "table-row").item(1)
                    val group = table.ownerDocument.createElementNS(ODF_TABLE_NAMESPACE, "table:$container")
                    table.insertBefore(group, middle)
                    group.appendChild(middle)
                }
            assertFailsWith<IllegalArgumentException> { OdsTableImport.read(bytes, null) }
            assertFailsWith<IllegalArgumentException> { OdsSpreadsheetDocumentCodec.decode(bytes) }
        }
    }

    @Test
    fun `merge ending at the last available column fits the grid`() {
        val bytes =
            workbook { document ->
                val sheet = document.spreadsheetTables.first()
                val table = sheet.odfElement
                val dom = table.ownerDocument
                val row = dom.createElementNS(ODF_TABLE_NAMESPACE, "table:table-row")
                while (table.hasChildNodes()) table.removeChild(table.firstChild)
                val columns = dom.createElementNS(ODF_TABLE_NAMESPACE, "table:table-column")
                columns.setAttributeNS(ODF_TABLE_NAMESPACE, "table:number-columns-repeated", "64")
                table.appendChild(columns)
                table.appendChild(row)
                val blanks = dom.createElementNS(ODF_TABLE_NAMESPACE, "table:table-cell")
                blanks.setAttributeNS(ODF_TABLE_NAMESPACE, "table:number-columns-repeated", "62")
                row.appendChild(blanks)
                val anchor = dom.createElementNS(ODF_TABLE_NAMESPACE, "table:table-cell")
                anchor.setAttributeNS(ODF_TABLE_NAMESPACE, "table:number-columns-spanned", "2")
                row.appendChild(anchor)
                row.appendChild(dom.createElementNS(ODF_TABLE_NAMESPACE, "table:covered-table-cell"))
            }
        assertEquals(
            64,
            OdsSpreadsheetDocumentCodec
                .decode(bytes)
                .table.columns.size,
        )
        assertEquals(
            64,
            OdsTableImport
                .read(bytes, null)
                .table.columns.size,
        )
    }

    private fun workbook(prepare: (OdfSpreadsheetDocument) -> Unit): ByteArray {
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        try {
            prepare(document)
            return ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray()
            }
        } finally {
            document.close()
        }
    }

    private companion object {
        const val ODF_TABLE_NAMESPACE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    }
}
