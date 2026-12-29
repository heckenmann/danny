/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.SpreadsheetWorksheetLimitException
import de.heckenmann.danny.office.requireWorksheetSize
import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import org.odftoolkit.odfdom.doc.OdfSpreadsheetDocument
import org.odftoolkit.odfdom.doc.table.OdfTable
import java.io.ByteArrayInputStream
import java.util.HashSet

/** Reads ODS worksheet grids through the shared ODFDOM adapter. */
internal object OdsSpreadsheetReadCodec {
    fun decode(bytes: ByteArray): OdsSpreadsheetSnapshot = decodeDocument(bytes, null, strictImport = false)

    /** Reads one selected worksheet under the stricter spreadsheet-import limits. */
    fun decodeForImport(
        bytes: ByteArray,
        selectedSheet: String?,
    ): OdsSpreadsheetSnapshot = decodeDocument(bytes, selectedSheet, strictImport = true)

    /** Lists workbook sheets using the same ODFDOM package reader as native table documents. */
    fun worksheetNames(bytes: ByteArray): List<String> {
        OdsPackagePreflight.verify(bytes)
        OdsSpreadsheetDocumentCodec.validateArchive(bytes)
        val document = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            return document.spreadsheetTables.map { it.tableName }.also { names ->
                require(names.size in 1..MAX_IMPORT_SHEETS && names.all { it.isNotBlank() } && names.distinct().size == names.size) {
                    "Unsupported spreadsheet sheet names."
                }
            }
        } finally {
            document.close()
        }
    }

    private fun decodeDocument(
        bytes: ByteArray,
        selectedSheet: String?,
        strictImport: Boolean,
    ): OdsSpreadsheetSnapshot {
        if (strictImport) OdsPackagePreflight.verify(bytes)
        OdsSpreadsheetDocumentCodec.validateArchive(bytes)
        val document = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            return decodeSelectedSheet(document, bytes, selectedSheet, strictImport)
        } finally {
            document.close()
        }
    }

    private fun decodeSelectedSheet(
        document: OdfSpreadsheetDocument,
        bytes: ByteArray,
        selectedSheet: String?,
        strictImport: Boolean,
    ): OdsSpreadsheetSnapshot {
        val sheets = document.spreadsheetTables
        val names = sheets.map { it.tableName }
        require(names.isNotEmpty() && names.all { it.isNotBlank() } && names.distinct().size == names.size) {
            "Unsupported spreadsheet sheet names."
        }
        requireImportLimit(strictImport, names.size <= MAX_IMPORT_SHEETS) { "The workbook has too many worksheets." }
        val index = selectedSheet?.let(names::indexOf) ?: 0
        require(index in names.indices) { "Spreadsheet sheet not found." }
        return decodeSheet(bytes, sheets[index], names, strictImport)
    }

    private fun decodeSheet(
        bytes: ByteArray,
        sheet: OdfTable,
        names: List<String>,
        strictImport: Boolean,
    ): OdsSpreadsheetSnapshot {
        val rowLimit = if (strictImport) MAX_IMPORT_ROWS else TableDocumentCodec.MAX_ROWS
        val columnLimit = if (strictImport) MAX_IMPORT_COLUMNS else TableDocumentCodec.MAX_COLUMNS
        val rowCount = OdsSpreadsheetGridBounds.rowCount(sheet, rowLimit)
        val columnCount = OdsSpreadsheetGridBounds.columnCount(sheet, columnLimit, inferFromRows = strictImport)
        requireImportLimit(
            strictImport,
            rowCount in 1..TableDocumentCodec.MAX_ROWS && columnCount in 1..TableDocumentCodec.MAX_COLUMNS,
        ) {
            "The selected worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_ROWS} rows and ${TableDocumentCodec.MAX_COLUMNS} columns."
        }
        requireImportLimit(strictImport, rowCount.toLong() * columnCount <= TableDocumentCodec.MAX_CELLS) {
            "The selected worksheet exceeds the Tables panel cell limit."
        }
        val read = readCells(sheet, rowCount, columnCount, strictImport)
        val table = TableDocument(sheet.tableName, List(columnCount) { TableColumn(OdsSpreadsheetDocumentCodec.columnName(it)) }, read.rows)
        encodeForSelectedFormat(table, strictImport)
        return OdsSpreadsheetSnapshot(
            bytes.copyOf(),
            sheet.tableName,
            table,
            read.readOnlyCells,
            names,
            read.formulaCount,
            read.missingFormulaCount,
        )
    }

    private fun readCells(
        sheet: OdfTable,
        rowCount: Int,
        columnCount: Int,
        strictImport: Boolean,
    ): OdsCellGrid {
        val readOnly = HashSet<WorkspaceTableCellPosition>()
        var formulaCount = 0
        var missingFormulaCount = 0
        val rows =
            List(rowCount) { row ->
                List(columnCount) { column ->
                    val cell = sheet.getCellByPosition(column, row)
                    val formula = !cell.formula.isNullOrBlank()
                    val display = cell.displayText.orEmpty()
                    if (formula) formulaCount++
                    if (formula && display.isEmpty()) missingFormulaCount++
                    requireImportLimit(strictImport, display.length <= MAX_IMPORT_CELL_TEXT) {
                        "A spreadsheet cell exceeds the supported text length."
                    }
                    if (formula || cell.ownerTableCell.rowIndex != row || cell.ownerTableCell.columnIndex != column) {
                        readOnly += WorkspaceTableCellPosition(row, column)
                    }
                    display
                }
            }
        return OdsCellGrid(rows, readOnly, formulaCount, missingFormulaCount)
    }

    private fun encodeForSelectedFormat(
        table: TableDocument,
        strictImport: Boolean,
    ) {
        try {
            TableDocumentCodec.encode(table)
        } catch (failure: IllegalArgumentException) {
            if (strictImport) throw SpreadsheetWorksheetLimitException("The selected worksheet exceeds the table import size limit.")
            throw failure
        }
    }

    private inline fun requireImportLimit(
        strictImport: Boolean,
        condition: Boolean,
        message: () -> String,
    ) {
        if (strictImport) {
            requireWorksheetSize(condition, message)
        } else {
            require(condition, message)
        }
    }

    /** Bounded worksheet values plus formula and merged-cell metadata. */
    private data class OdsCellGrid(
        /** Rectangular display values with blank cells preserved. */
        val rows: List<List<String>>,
        /** Formula and merged cells that the native editor cannot safely modify. */
        val readOnlyCells: Set<WorkspaceTableCellPosition>,
        /** Number of formula cells represented by their stored display values. */
        val formulaCount: Int,
        /** Number of formula cells without a stored display value. */
        val missingFormulaCount: Int,
    )

    private const val MAX_IMPORT_SHEETS = 64
    private const val MAX_IMPORT_ROWS = 128
    private const val MAX_IMPORT_COLUMNS = 64
    private const val MAX_IMPORT_CELL_TEXT = 1_024
}
