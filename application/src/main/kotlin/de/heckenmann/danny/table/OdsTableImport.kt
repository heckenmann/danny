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
        val snapshot = OdsSpreadsheetReadCodec.decodeForImport(bytes, requestedSheet)
        val warnings =
            spreadsheetImportWarnings(
                snapshot.formulaCount > 0,
                snapshot.missingFormulaCount > 0,
            )
        return SpreadsheetImportSelection(
            snapshot.sheetNames,
            snapshot.sheetName,
            TableImportConversion.sheet("Imported table", snapshot.table.columns.size, snapshot.table.rows),
            warnings,
        )
    }
}
