/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OdsTableImportTest {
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
            workbook(
                """
                <t:table-row t:number-rows-repeated="2"><t:table-cell/></t:table-row>
                <t:table-row><t:table-cell/><t:table-cell><x:p>Grün<x:s x:c="2"/>🌲</x:p></t:table-cell>
                  <t:table-cell o:value-type="boolean" o:boolean-value="true"/></t:table-row>
                <t:table-row t:number-rows-repeated="99999"><t:table-cell t:number-columns-repeated="99999"/></t:table-row>
                """.trimIndent(),
            )
        assertEquals(
            listOf(listOf("", "", ""), listOf("", "", ""), listOf("", "Grün  🌲", "true")),
            OdsTableImport.read(ods, null).table.rows,
        )
    }

    @Test
    fun `rejects actual cropped data rather than importing a misleading subset`() {
        val rows = """<t:table-row t:number-rows-repeated="129"><t:table-cell><x:p>value</x:p></t:table-cell></t:table-row>"""
        val columns = """<t:table-row><t:table-cell t:number-columns-repeated="65"><x:p>value</x:p></t:table-cell></t:table-row>"""
        val longValue = """<t:table-row><t:table-cell><x:p>${"x".repeat(1025)}</x:p></t:table-cell></t:table-row>"""
        listOf(rows, columns, longValue).forEach {
            assertFailsWith<IllegalArgumentException> { OdsTableImport.read(workbook(it), null) }
        }
        assertFailsWith<IllegalArgumentException> { OdsTableImport.read("not a workbook".toByteArray(), null) }
    }

    @Test
    fun `oversized first ODS sheet still allows a different worksheet to be selected`() {
        val cell = "<t:table-cell><x:p>value</x:p></t:table-cell>"
        val bytes = workbook("<t:table-row t:number-rows-repeated=\"129\">$cell</t:table-row>", "<t:table-row>$cell</t:table-row>")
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

    private fun workbook(
        rows: String,
        secondRows: String? = null,
    ): ByteArray {
        val mime = "application/vnd.oasis.opendocument.spreadsheet"
        val manifest =
            """
            <m:manifest xmlns:m="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
              <m:file-entry m:full-path="/" m:media-type="$mime"/>
              <m:file-entry m:full-path="content.xml" m:media-type="text/xml"/>
            </m:manifest>
            """.trimIndent()
        val secondTable = secondRows?.let { """<t:table t:name="Second">$it</t:table>""" }.orEmpty()
        val content =
            """
            <o:document-content xmlns:o="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:t="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:x="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <o:body><o:spreadsheet><t:table t:name="Sheet">$rows</t:table>$secondTable</o:spreadsheet></o:body>
            </o:document-content>
            """.trimIndent()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            mapOf("mimetype" to mime, "META-INF/manifest.xml" to manifest, "content.xml" to content).forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
