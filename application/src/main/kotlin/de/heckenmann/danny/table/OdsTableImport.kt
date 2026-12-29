/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

/** Converts a selected ODS sheet using the shared, package-validated worksheet reader. */
internal object OdsTableImport {
    /** Returns document-order sheet names, selected data, and explicit lossy-conversion warnings. */
    fun read(
        bytes: ByteArray,
        requestedSheet: String?,
    ): SpreadsheetImportSelection {
        val preview = OdsWorksheetPreview.readForImport(bytes, requestedSheet)
        val rows = (preview.cells.maxOfOrNull { it.row } ?: -1) + 1
        val columns = (preview.cells.maxOfOrNull { it.column } ?: -1) + 1
        val values = List(rows) { MutableList(columns) { "" } }
        preview.cells.forEach { cell -> values[cell.row][cell.column] = cell.display }
        val warnings =
            spreadsheetImportWarnings(
                preview.cells.any { it.formula },
                preview.cells.any { it.formula && it.display.isEmpty() },
            )
        return SpreadsheetImportSelection(
            preview.sheets,
            preview.selectedSheet,
            TableImportConversion.sheet("Imported table", columns, values),
            warnings,
        )
    }
}
