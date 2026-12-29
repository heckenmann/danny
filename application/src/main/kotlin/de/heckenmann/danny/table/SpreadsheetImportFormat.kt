/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.office.SpreadsheetReadLimits
import de.heckenmann.danny.office.SpreadsheetReader
import de.heckenmann.danny.office.SpreadsheetWorksheetLimitException

/** Selects a strict reader using archive contents, independent of filenames or upload metadata. */
internal enum class SpreadsheetImportFormat {
    ODS,
    XLSX,
    ;

    fun read(
        bytes: ByteArray,
        requestedSheet: String?,
    ): SpreadsheetImportSelection =
        when (this) {
            ODS -> OdsTableImport.read(bytes, requestedSheet)
            XLSX -> readXlsx(bytes, requestedSheet)
        }

    fun sheetNames(bytes: ByteArray): List<String> =
        when (this) {
            ODS -> OdsSpreadsheetReadCodec.worksheetNames(bytes)
            XLSX -> SpreadsheetReader.sheetNames(bytes)
        }

    companion object {
        private val limits = SpreadsheetReadLimits(rows = 128, columns = 64, cellChars = 1_024)

        fun detect(bytes: ByteArray): SpreadsheetImportFormat {
            var ods = false
            var xlsx = false
            OdsZipEnvelope.entryCount(bytes) { name ->
                ods = ods || name == "mimetype"
                xlsx = xlsx || name.equals("[Content_Types].xml", ignoreCase = true)
            }
            require(ods != xlsx) { "Select a Danny table or a supported ODS or XLSX workbook." }
            return if (xlsx) XLSX else ODS
        }

        private fun readXlsx(
            bytes: ByteArray,
            requestedSheet: String?,
        ): SpreadsheetImportSelection {
            val sheet = SpreadsheetReader.read(bytes, requestedSheet, limits)
            val columns = sheet.rows.firstOrNull()?.size ?: 0
            return SpreadsheetImportSelection(
                sheet.sheets,
                sheet.selected,
                try {
                    TableImportConversion.sheet("Imported table", columns, sheet.rows)
                } catch (
                    _: IllegalArgumentException,
                ) {
                    throw SpreadsheetWorksheetLimitException("The selected worksheet exceeds the table import size limit.")
                },
                spreadsheetImportWarnings(sheet.hasFormulas, sheet.missingCachedValues),
            )
        }
    }
}

/** Format-independent result before an import lease is issued. */
internal data class SpreadsheetImportSelection(
    /** Available worksheet names in file order. */
    val sheets: List<String>,
    /** Worksheet represented by the converted table. */
    val selectedSheet: String,
    /** Native data constructed from the chosen worksheet. */
    val table: TableDocument,
    /** Conversion limitations to disclose in the preview. */
    val warnings: List<String>,
)

internal fun spreadsheetImportWarnings(
    containsFormulas: Boolean,
    missingFormulaValues: Boolean,
): List<String> =
    buildList {
        add("Only cell values are imported. Formatting and merged-cell layout are not retained.")
        add("Empty trailing rows and columns are omitted; gaps inside the data are preserved.")
        if (containsFormulas) add("Formulas are copied as stored values, not calculated.")
        if (missingFormulaValues) add("Formula cells without a visible stored value are blank.")
    }
