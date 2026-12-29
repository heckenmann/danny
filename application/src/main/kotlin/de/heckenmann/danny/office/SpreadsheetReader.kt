/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.office

import org.apache.poi.ooxml.POIXMLException
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFRelation
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipInputStream

/** A POI-independent rectangular view for Office reads and table imports. */
internal data class SpreadsheetSheetRead(
    /** Worksheet names in workbook order. */
    val sheets: List<String>,
    /** Worksheet represented by the result. */
    val selected: String,
    /** Rectangular grid of literal displayed values. */
    val rows: List<List<String>>,
    /** Whether the worksheet contains formulas. */
    val hasFormulas: Boolean,
    /** Whether any formula lacks a stored result. */
    val missingCachedValues: Boolean,
)

/** Bounds for a request; meaningful cells outside the rectangle are rejected, not silently clipped. */
internal data class SpreadsheetReadLimits(
    /** Maximum supported row count. */
    val rows: Int,
    /** Maximum supported column count. */
    val columns: Int,
    /** Maximum stored text length per cell. */
    val cellChars: Int,
) {
    init {
        require(rows in 1..1_024 && columns in 1..256 && cellChars in 1..4_096)
        require(rows.toLong() * columns * cellChars <= 16_777_216L) { "Spreadsheet read budget is too large." }
    }
}

/** Common read-only OOXML adapter. No formula evaluator, external-link resolver or document writes. */
internal object SpreadsheetReader {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_INFLATED_BYTES = 12 * 1024 * 1024
    private const val MAX_PART_BYTES = 4 * 1024 * 1024
    private const val MAX_PARTS = 256
    private const val MAX_SHEETS = 64

    fun read(
        bytes: ByteArray,
        selected: String?,
        limits: SpreadsheetReadLimits,
    ): SpreadsheetSheetRead =
        withWorkbook(bytes) { book, names ->
            val name = selected ?: names.first()
            require(name in names) { "Spreadsheet sheet not found." }
            readSheet(names, book.getSheet(name), limits)
        }

    fun sheetNames(bytes: ByteArray): List<String> = withWorkbook(bytes) { _, names -> names }

    private fun <T> withWorkbook(
        bytes: ByteArray,
        read: (XSSFWorkbook, List<String>) -> T,
    ): T =
        try {
            verifyPackage(bytes)
            XSSFWorkbook(bytes.inputStream()).use { book ->
                require(book.packagePart.contentType == XSSFRelation.WORKBOOK.contentType) { "Select a standard XLSX workbook." }
                require(book.numberOfSheets in 1..MAX_SHEETS) { "A workbook must contain between 1 and 64 sheets." }
                val names = List(book.numberOfSheets, book::getSheetName)
                read(book, names)
            }
        } catch (_: IOException) {
            throw IllegalArgumentException("The XLSX workbook is unreadable.")
        } catch (_: POIXMLException) {
            throw IllegalArgumentException("The XLSX workbook is unreadable.")
        }

    private fun readSheet(
        names: List<String>,
        sheet: XSSFSheet,
        limits: SpreadsheetReadLimits,
    ): SpreadsheetSheetRead {
        val formatting = DataFormatter(Locale.ROOT).apply { setUseCachedValuesForFormulaCells(true) }
        val values = mutableMapOf<Pair<Int, Int>, String>()
        var rows = 0
        var columns = 0
        var hasFormulas = false
        var missing = false
        for (row in sheet) {
            for (cell in row) {
                val formula = cell.cellType == CellType.FORMULA
                val absentCache = formula && (cell as org.apache.poi.xssf.usermodel.XSSFCell).rawValue == null
                val text = if (absentCache) "" else formatting.formatCellValue(cell)
                if (text.isEmpty() && !formula) continue
                requireWorksheetSize(
                    row.rowNum < limits.rows && cell.columnIndex < limits.columns,
                ) { "Spreadsheet cells exceed the supported area." }
                requireWorksheetSize(text.length <= limits.cellChars) { "A spreadsheet cell exceeds the supported text length." }
                values[row.rowNum to cell.columnIndex] = text
                rows = maxOf(rows, row.rowNum + 1)
                columns = maxOf(columns, cell.columnIndex + 1)
                hasFormulas = hasFormulas || formula
                missing = missing || absentCache
            }
        }
        val rectangle = List(rows) { row -> List(columns) { column -> values[row to column].orEmpty() } }
        return SpreadsheetSheetRead(names, sheet.sheetName, rectangle, hasFormulas, missing)
    }

    /** Bound decompression before POI creates workbook objects, without changing global POI settings. */
    private fun verifyPackage(bytes: ByteArray) {
        require(bytes.size in 1..MAX_BYTES) { "XLSX exceeds the supported file size." }
        val entries = mutableSetOf<String>()
        val buffer = ByteArray(8_192)
        var total = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                require(entries.size < MAX_PARTS && entries.add(name.lowercase(Locale.ROOT))) { "Invalid XLSX package directory." }
                var part = 0
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    part += count
                    total += count
                    require(part <= MAX_PART_BYTES && total <= MAX_INFLATED_BYTES) { "XLSX exceeds the expanded size limit." }
                }
            }
        }
        require("[content_types].xml" in entries) { "Select a standard XLSX workbook." }
    }
}
