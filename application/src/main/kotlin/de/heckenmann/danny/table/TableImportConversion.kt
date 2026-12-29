/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

/** Converts parsed import data without choosing or mutating a managed destination. */
internal object TableImportConversion {
    /** Uses the native document reader and preserves all columns, cells and display hints. */
    fun native(
        name: String,
        bytes: ByteArray,
    ): TableDocument = TableDocumentCodec.decode(bytes).copy(name = name).also { TableDocumentCodec.encode(it) }

    /**
     * Adapts the selected sheet's bounded grid of stored display values.
     * The declared width includes trailing blank columns; absent cells become empty text.
     * The first spreadsheet row is data, never an inferred header.
     */
    fun sheet(
        name: String,
        columnCount: Int,
        rows: List<List<String>>,
    ): TableDocument {
        require(columnCount in 0..TableDocumentCodec.MAX_COLUMNS && rows.size <= TableDocumentCodec.MAX_ROWS) {
            "The selected sheet exceeds the table row or column limit."
        }
        require(columnCount * rows.size <= TableDocumentCodec.MAX_CELLS) {
            "The selected sheet exceeds the table cell limit."
        }
        require(rows.all { it.size <= columnCount }) { "The selected sheet contains cells outside its declared grid." }

        val columns = List(columnCount) { TableColumn("Column ${it + 1}") }
        val table =
            TableDocument(
                name,
                columns,
                rows.map { row -> List(columnCount) { row.getOrElse(it) { "" } } },
            )
        // Apply the same name, text and serialized-size limits as normal table writes.
        TableDocumentCodec.encode(table)
        return table
    }
}
