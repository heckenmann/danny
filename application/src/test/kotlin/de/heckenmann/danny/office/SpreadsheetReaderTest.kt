/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.office

import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpreadsheetReaderTest {
    private val limits = SpreadsheetReadLimits(128, 64, 1_024)

    @Test
    fun `reads a selected sheet with sparse cells Unicode and unavailable formula cache`() {
        val bytes =
            workbook {
                createSheet("Intro").createRow(0).createCell(0).setCellValue("Overview")
                val sheet = createSheet("Inventory")
                sheet.createRow(0).createCell(2).setCellValue("Grüße")
                val row = sheet.createRow(2)
                row.createCell(0).setCellValue(true)
                row.createCell(1).cellFormula = "1+2"
            }
        val sheet = SpreadsheetReader.read(bytes, "Inventory", limits)
        assertEquals(listOf("Intro", "Inventory"), sheet.sheets)
        assertEquals("Inventory", sheet.selected)
        assertEquals(listOf(listOf("", "", "Grüße"), listOf("", "", ""), listOf("TRUE", "", "")), sheet.rows)
        assertTrue(sheet.hasFormulas)
        assertTrue(sheet.missingCachedValues)
        assertFailsWith<IllegalArgumentException> { SpreadsheetReader.read(bytes, "Missing", limits) }
    }

    @Test
    fun `formats a preexisting cached value without recalculating it`() {
        val bytes =
            workbook {
                val cell = createSheet("Cache").createRow(0).createCell(0)
                cell.cellFormula = "1+2"
                cell.setCellValue(99.0)
            }
        val sheet = SpreadsheetReader.read(bytes, null, limits)
        assertEquals(listOf(listOf("99")), sheet.rows)
        assertTrue(sheet.hasFormulas)
        assertFalse(sheet.missingCachedValues)
    }

    @Test
    fun `limits reject meaningful truncated cells and oversized expanded input`() {
        val bytes = workbook { createSheet("Long").createRow(128).createCell(0).setCellValue("Out of range") }
        val limitsFailure = assertFailsWith<IllegalArgumentException> { SpreadsheetReader.read(bytes, null, limits) }
        assertTrue(limitsFailure.message.orEmpty().contains("supported area"))

        val payload = ByteArrayOutputStream()
        ZipOutputStream(payload).use {
            it.putNextEntry(ZipEntry("oversized"))
            repeat(513) { _ -> it.write(ByteArray(8_192)) }
        }
        val expandedFailure =
            assertFailsWith<IllegalArgumentException> {
                SpreadsheetReader.read(payload.toByteArray(), null, limits)
            }
        assertTrue(expandedFailure.message.orEmpty().contains("expanded size"))
        assertFailsWith<IllegalArgumentException> { SpreadsheetReader.read(byteArrayOf(1, 2, 3), null, limits) }
    }

    private fun workbook(create: XSSFWorkbook.() -> Unit): ByteArray =
        XSSFWorkbook().use { book ->
            book.create()
            ByteArrayOutputStream().also(book::write).toByteArray()
        }
}
