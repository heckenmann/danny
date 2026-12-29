/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import org.odftoolkit.odfdom.doc.OdfSpreadsheetDocument
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.HashSet
import java.util.zip.ZipFile

/** Reads and edits bounded ODS workbooks while retaining their original package and sheet structure. */
internal object OdsSpreadsheetDocumentCodec {
    const val MAX_COMPRESSED_BYTES = 16 * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES = 64 * 1024 * 1024
    const val MAX_ZIP_ENTRIES = 4_096

    /** Loads the first worksheet as a bounded cell grid and retains the exact source bytes for revision checks. */
    fun decode(bytes: ByteArray): OdsSpreadsheetSnapshot {
        validateArchive(bytes)
        val document = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            val sheet = document.spreadsheetTables.firstOrNull() ?: error("The spreadsheet has no worksheet.")
            val rowCount = OdsSpreadsheetGridBounds.rowCount(sheet)
            val columnCount = OdsSpreadsheetGridBounds.columnCount(sheet)
            require(rowCount in 1..TableDocumentCodec.MAX_ROWS && columnCount in 1..TableDocumentCodec.MAX_COLUMNS) {
                "The first worksheet exceeds the Tables panel limit of ${TableDocumentCodec.MAX_ROWS} rows and ${TableDocumentCodec.MAX_COLUMNS} columns."
            }
            require(rowCount.toLong() * columnCount <= TableDocumentCodec.MAX_CELLS) {
                "The first worksheet exceeds the Tables panel cell limit."
            }
            val columns = List(columnCount) { columnName(it) }
            val readOnlyCells = HashSet<WorkspaceTableCellPosition>()
            val rows =
                List(rowCount) { row ->
                    List(columnCount) { column ->
                        val cell = sheet.getCellByPosition(column, row)
                        val owner = cell.ownerTableCell
                        if (!cell.formula.isNullOrBlank() || owner.rowIndex != row || owner.columnIndex != column) {
                            readOnlyCells += WorkspaceTableCellPosition(row, column)
                        }
                        cell.displayText.orEmpty()
                    }
                }
            val table = TableDocument(sheet.tableName, columns.map(::TableColumn), rows)
            TableDocumentCodec.encode(table)
            return OdsSpreadsheetSnapshot(
                bytes.copyOf(),
                sheet.tableName,
                table,
                readOnlyCells,
            )
        } finally {
            document.close()
        }
    }

    /** Creates a new ODS workbook with one worksheet and literal text values. */
    fun create(table: TableDocument): ByteArray {
        TableDocumentCodec.encode(table)
        require(table.name.length <= MAX_SHEET_NAME_LENGTH && table.name.none { it in ODF_FORBIDDEN_SHEET_NAME_CHARACTERS }) {
            "OpenDocument worksheet names must be at most $MAX_SHEET_NAME_LENGTH characters and cannot contain : / \\ ? * [ or ]."
        }
        require(table.columns.isNotEmpty()) { "An ODS worksheet needs at least one column." }
        require(table.rows.isNotEmpty()) { "An ODS worksheet needs at least one row." }
        require(table.rows.size.toLong() * table.columns.size <= TableDocumentCodec.MAX_CELLS) {
            "The worksheet exceeds the Tables panel cell limit."
        }
        val document = OdfSpreadsheetDocument.newSpreadsheetDocument()
        try {
            val sheet = document.spreadsheetTables.firstOrNull() ?: error("ODFDOM did not create a worksheet.")
            sheet.setTableName(table.name)
            require(table.rows.size <= TableDocumentCodec.MAX_ROWS && table.columns.size <= TableDocumentCodec.MAX_COLUMNS) {
                "The worksheet exceeds the Tables panel size limit."
            }
            if (sheet.rowCount > table.rows.size) sheet.removeRowsByIndex(table.rows.size, sheet.rowCount - table.rows.size)
            if (sheet.columnCount >
                table.columns.size
            ) {
                sheet.removeColumnsByIndex(table.columns.size, sheet.columnCount - table.columns.size)
            }
            while (sheet.rowCount < table.rows.size) sheet.appendRow()
            while (sheet.columnCount < table.columns.size) sheet.appendColumn()
            table.rows.forEachIndexed { row, values ->
                values.forEachIndexed { column, value -> sheet.getCellByPosition(column, row).setStringValue(value) }
            }
            return ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray().also { require(it.size <= MAX_COMPRESSED_BYTES) { "ODS document exceeds its file-size limit." } }
            }
        } finally {
            document.close()
        }
    }

    /** Changes existing literal cells only; formulas, merged ranges, styles, and other sheets remain untouched. */
    fun replaceCells(
        bytes: ByteArray,
        snapshot: OdsSpreadsheetSnapshot,
        updated: TableDocument,
    ): ByteArray {
        require(updated.name == snapshot.sheetName) { "Worksheet names cannot be changed in the Tables panel." }
        require(updated.columns == snapshot.table.columns) { "ODS worksheet column structure cannot be changed in the Tables panel." }
        require(updated.rows.size == snapshot.table.rows.size && updated.rows.all { it.size == snapshot.table.columns.size }) {
            "ODS worksheet row and column structure cannot be changed in the Tables panel."
        }
        val document = OdfSpreadsheetDocument.loadDocument(ByteArrayInputStream(bytes))
        try {
            val sheet = document.spreadsheetTables.firstOrNull() ?: error("The spreadsheet has no worksheet.")
            require(
                sheet.tableName == snapshot.sheetName &&
                    sheet.rowCount == snapshot.table.rows.size &&
                    sheet.columnCount == snapshot.table.columns.size,
            ) {
                "The ODS worksheet structure changed. Reopen the current workbook before saving."
            }
            updated.rows.forEachIndexed { row, values ->
                values.forEachIndexed { column, value ->
                    if (value != snapshot.table.rows[row][column]) {
                        val cell = sheet.getCellByPosition(column, row)
                        require(cell.ownerTableCell.rowIndex == row && cell.ownerTableCell.columnIndex == column) {
                            "Editing cells inside merged ranges is not supported; no workbook changes were saved."
                        }
                        require(cell.formula.isNullOrBlank()) {
                            "Formula cells cannot be edited in the Tables panel; the original formula was preserved."
                        }
                        cell.setStringValue(value)
                    }
                }
            }
            return ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray().also { require(it.size <= MAX_COMPRESSED_BYTES) { "ODS document exceeds its file-size limit." } }
            }
        } finally {
            document.close()
        }
    }

    /** Rejects oversized and malformed ZIP streams before ODFDOM opens the package. */
    private fun validateArchive(bytes: ByteArray) {
        require(bytes.size in 1..MAX_COMPRESSED_BYTES) { "ODS document exceeds its file-size limit." }
        val archive = Files.createTempFile("danny-ods-", ".ods")
        try {
            Files.write(archive, bytes)
            ZipFile(archive.toFile(), StandardCharsets.UTF_8).use { zip ->
                val summary = inspectArchive(zip)
                require(
                    summary.firstEntry == "mimetype" &&
                        summary.mimeType.decodeToString() == ODS_MIME_TYPE &&
                        summary.hasContent &&
                        summary.hasManifest,
                ) { "The selected file is not a complete ODS workbook." }
            }
        } finally {
            Files.deleteIfExists(archive)
        }
    }

    private fun inspectArchive(zip: ZipFile): ArchiveSummary {
        var totalBytes = 0L
        var entryCount = 0
        var firstEntry: String? = null
        var mimeType = ByteArray(0)
        var hasContent = false
        var hasManifest = false
        val names = HashSet<String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            entryCount++
            require(entryCount <= MAX_ZIP_ENTRIES) { "ODS document contains too many package entries." }
            require(isSafeEntryName(entry.name)) { "ODS document contains an invalid package path." }
            require(names.add(entry.name)) { "ODS document contains duplicate package paths." }
            if (firstEntry == null) firstEntry = entry.name
            if (!entry.isDirectory && entry.name == "content.xml") hasContent = true
            if (!entry.isDirectory && entry.name == "META-INF/manifest.xml") hasManifest = true
            val (entryBytes, captured) = readArchiveEntry(zip, entry, MAX_UNCOMPRESSED_BYTES - totalBytes)
            totalBytes += entryBytes
            require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "ODS document expands beyond its uncompressed size limit." }
            if (entry.name == "mimetype") mimeType = captured ?: ByteArray(0)
        }
        return ArchiveSummary(firstEntry, mimeType, hasContent, hasManifest)
    }

    private fun readArchiveEntry(
        zip: ZipFile,
        entry: java.util.zip.ZipEntry,
        remainingBytes: Long,
    ): Pair<Long, ByteArray?> {
        if (entry.isDirectory) {
            require(entry.size == 0L) { "ODS directory entry has unexpected content." }
            return 0L to null
        }
        if (entry.name == "mimetype") require(entry.size in 1..MAX_MIME_TYPE_BYTES.toLong()) { "ODS package media type is invalid." }
        var entryBytes = 0L
        val captured = if (entry.name == "mimetype") ByteArrayOutputStream() else null
        val buffer = ByteArray(8 * 1024)
        zip.getInputStream(entry).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                entryBytes += read
                require(entryBytes <= remainingBytes) { "ODS document expands beyond its uncompressed size limit." }
                captured?.write(buffer, 0, read)
            }
        }
        require(entryBytes == entry.size) { "ODS package entry size does not match its directory." }
        return entryBytes to captured?.toByteArray()
    }

    /** Bounded package facts verified before ODFDOM loads the workbook. */
    private data class ArchiveSummary(
        /** First central-directory entry, which must be the ODF package media type. */
        val firstEntry: String?,
        /** Contents of the bounded ODF package media-type entry. */
        val mimeType: ByteArray,
        /** Whether the package includes its spreadsheet content. */
        val hasContent: Boolean,
        /** Whether the package includes its manifest. */
        val hasManifest: Boolean,
    )

    private fun isSafeEntryName(name: String): Boolean =
        name.length in 1..512 && !name.startsWith('/') && '\\' !in name && name.split('/').none { it == ".." || it == "." }

    private fun columnName(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value--
            result.append(('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.reverse().toString()
    }

    private const val MAX_SHEET_NAME_LENGTH = 31
    private const val MAX_MIME_TYPE_BYTES = 128
    private const val ODS_MIME_TYPE = "application/vnd.oasis.opendocument.spreadsheet"
    private const val ODF_FORBIDDEN_SHEET_NAME_CHARACTERS = ":/\\?*[]"
}

/** The worksheet content and original workbook bytes observed at one managed file revision. */
internal data class OdsSpreadsheetSnapshot(
    /** Complete exact source revision retained for cell-level edits. */
    val originalBytes: ByteArray,
    /** Name of the selected first worksheet. */
    val sheetName: String,
    /** Bounded grid currently visible in the Tables panel. */
    val table: TableDocument,
    /** Formula and merged-cell placeholders that the panel cannot modify safely. */
    val readOnlyCells: Set<WorkspaceTableCellPosition>,
)
