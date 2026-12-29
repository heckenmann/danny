/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.requireWorksheetSize
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

/** A bounded worksheet window for the desktop grid. It does not evaluate formulas or alter the workbook. */
internal object OdsWorksheetPreview {
    private const val TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    private const val ROWS = 128
    private const val COLUMNS = 64
    private const val MAX_SHEET_NAME = 256
    private const val MAX_SHEETS = 64

    fun read(
        bytes: ByteArray,
        requestedSheet: String?,
        rowOffset: Int = 0,
        columnOffset: Int = 0,
    ): OdsPreview = read(bytes, requestedSheet, rowOffset, columnOffset, strictImport = false)

    /** Uses the same validated parser, but rejects data outside the import grid instead of cropping it. */
    fun readForImport(
        bytes: ByteArray,
        requestedSheet: String?,
    ): OdsPreview = read(bytes, requestedSheet, 0, 0, strictImport = true)

    private fun read(
        bytes: ByteArray,
        requestedSheet: String?,
        rowOffset: Int,
        columnOffset: Int,
        strictImport: Boolean,
    ): OdsPreview {
        require(rowOffset in 0..384 && columnOffset in 0..192) { "Spreadsheet preview is outside the editing area." }
        return OdsPackagePreflight.readContent(bytes) { reader ->
            var visible: List<OdsPreviewCell>? = null
            var selected: String? = null
            val names =
                scanSheets(reader) { name ->
                    if (requestedSheet == name || requestedSheet == null && selected == null) {
                        selected = name
                        visible = readSheet(reader, rowOffset, columnOffset, strictImport)
                    } else {
                        reader.skipElement()
                    }
                }
            OdsPreview(names, requireNotNull(selected) { "Spreadsheet sheet not found." }, checkNotNull(visible))
        }
    }

    fun sheetNames(bytes: ByteArray): List<String> =
        OdsPackagePreflight.readContent(bytes) { reader -> scanSheets(reader) { reader.skipElement() } }

    /** The visitor consumes the current worksheet and leaves the reader at its closing tag. */
    private fun scanSheets(
        reader: XMLStreamReader,
        visit: (String) -> Unit,
    ): List<String> {
        val names = mutableListOf<String>()
        var depth = 0
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth += 1
                    if (depth == 4 && reader.matches(TABLE, "table")) {
                        val name = reader.getAttributeValue(TABLE, "name").orEmpty()
                        require(name.length in 1..MAX_SHEET_NAME && names.size < MAX_SHEETS && name !in names) {
                            "Unsupported spreadsheet sheet names."
                        }
                        names += name
                        visit(name)
                        depth -= 1
                    }
                }
                XMLStreamConstants.END_ELEMENT -> depth -= 1
            }
        }
        return names
    }

    private fun readSheet(
        reader: XMLStreamReader,
        rowOffset: Int,
        columnOffset: Int,
        strictImport: Boolean,
    ): List<OdsPreviewCell> {
        val cells = mutableListOf<OdsPreviewCell>()
        var row = 0
        while (reader.nextTag() == XMLStreamConstants.START_ELEMENT) {
            if (reader.matches(TABLE, "table-row")) {
                val limit = rowOffset + ROWS
                val repeat = reader.repeat("number-rows-repeated")
                val end = endIndex(row, repeat, limit)
                val start = maxOf(row, rowOffset)
                val spills = repeat > (limit - row)
                if (strictImport || start < end) {
                    cells += readRow(reader, start, end, columnOffset, strictImport, spills)
                } else {
                    reader.skipElement()
                }
                row = end
            } else {
                require(reader.namespaceURI != TABLE || reader.localName !in groupedRows) {
                    "Grouped spreadsheet rows are not supported in the preview."
                }
                reader.skipElement()
            }
        }
        return cells
    }

    private fun readRow(
        reader: XMLStreamReader,
        firstRow: Int,
        lastRow: Int,
        columnOffset: Int,
        strictImport: Boolean,
        rowSpills: Boolean,
    ): List<OdsPreviewCell> {
        val cells = mutableListOf<OdsPreviewCell>()
        var column = 0
        while (reader.nextTag() == XMLStreamConstants.START_ELEMENT) {
            if (!reader.isTableCell()) {
                reader.skipElement()
                continue
            }
            val start = maxOf(column, columnOffset)
            val repeat = reader.repeat("number-columns-repeated")
            val limit = columnOffset + COLUMNS
            val columnSpills = repeat > (limit - column)
            column = endIndex(column, repeat, limit)
            if (!strictImport && start >= column) {
                reader.skipElement()
                continue
            }
            val (display, formula, editable) = OdsCellPreviewReader.readCell(reader, strictImport)
            if (!keepCell(display, formula, editable, strictImport)) continue
            if (strictImport) {
                requireWorksheetSize(!(rowSpills || columnSpills)) {
                    "ODS import supports data within the first 128 rows and 64 columns."
                }
            }
            for (row in firstRow until lastRow) {
                for (position in start until column) {
                    cells += OdsPreviewCell(row, position, display, formula, editable)
                }
            }
        }
        return cells
    }

    private fun XMLStreamReader.isTableCell(): Boolean =
        namespaceURI == TABLE && (localName == "table-cell" || localName == "covered-table-cell")

    private fun keepCell(
        display: String,
        formula: Boolean,
        editable: Boolean,
        strictImport: Boolean,
    ): Boolean = display.isNotEmpty() || formula || (!strictImport && editable)

    private fun XMLStreamReader.repeat(name: String): Long {
        val value = getAttributeValue(TABLE, name) ?: return 1
        return requireNotNull(value.toLongOrNull()?.takeIf { it > 0 }) { "Invalid spreadsheet repetition." }
    }

    private fun endIndex(
        index: Int,
        repeat: Long,
        maximum: Int,
    ): Int = index + minOf(repeat, (maximum - index).toLong()).toInt()

    private fun XMLStreamReader.matches(
        namespace: String,
        name: String,
    ): Boolean = namespaceURI == namespace && localName == name

    private val groupedRows = setOf("table-row-group", "table-rows", "table-header-rows")
}

/** Bounded display data for one sheet of a workbook. */
internal data class OdsPreview(
    /** Worksheet names in document order. */
    val sheets: List<String>,
    /** Worksheet represented by the cell data. */
    val selectedSheet: String,
    /** Visible cells with absolute source coordinates. */
    val cells: List<OdsPreviewCell>,
)

/** Display and editing information for one source cell. */
internal data class OdsPreviewCell(
    /** Zero-based source row. */
    val row: Int,
    /** Zero-based source column. */
    val column: Int,
    /** Bounded text or cached value rendered in the grid. */
    val display: String,
    /** Whether the original cell contains a formula. */
    val formula: Boolean,
    /** Whether the cell can be edited without losing unsupported features. */
    val editable: Boolean,
)
