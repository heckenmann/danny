/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

/** Changes table shape at a single observed revision; removed indexes refer to the original ordering. */
internal object TableShapeEdits {
    /** Appends complete rows without inferring or changing any column. */
    fun addRows(
        table: TableDocument,
        rows: List<List<String>>,
    ): TableDocument {
        require(rows.isNotEmpty() && rows.size <= TableDocumentCodec.MAX_ROWS - table.rows.size)
        require(table.columns.isNotEmpty() && rows.all { it.size == table.columns.size })
        return table.copy(rows = table.rows + rows)
    }

    /** Removes the chosen rows together, without offset shifts between indexes. */
    fun removeRows(
        table: TableDocument,
        indexes: List<Int>,
    ): TableDocument = table.copy(rows = without(table.rows, indexes))

    /** Appends named columns and fills their existing row cells with empty strings. */
    fun addColumns(
        table: TableDocument,
        columns: List<TableColumn>,
    ): TableDocument {
        require(columns.isNotEmpty() && columns.size <= TableDocumentCodec.MAX_COLUMNS - table.columns.size)
        val width = table.columns.size + columns.size
        require(table.rows.size * width <= TableDocumentCodec.MAX_CELLS)
        val blanks = List(columns.size) { "" }
        return table.copy(columns = table.columns + columns, rows = table.rows.map { it + blanks })
    }

    /** Removes the specified columns and the matching cells in each row. */
    fun removeColumns(
        table: TableDocument,
        indexes: List<Int>,
    ): TableDocument {
        val removed = checkedIndexes(table.columns.size, indexes)
        require(table.rows.isEmpty() || removed.size < table.columns.size)
        val retained = table.columns.indices.filterNot { it in removed }
        return table.copy(columns = retained.map(table.columns::get), rows = table.rows.map { row -> retained.map(row::get) })
    }

    /** Renames an existing column while keeping its type hint and cells. */
    fun renameColumn(
        table: TableDocument,
        index: Int,
        name: String,
    ): TableDocument {
        require(index in table.columns.indices)
        val columns = table.columns.toMutableList()
        columns[index] = columns[index].copy(name = name)
        return table.copy(columns = columns)
    }

    private fun <T> without(
        values: List<T>,
        indexes: List<Int>,
    ): List<T> {
        val removed = checkedIndexes(values.size, indexes)
        return values.filterIndexed { index, _ -> index !in removed }
    }

    private fun checkedIndexes(
        size: Int,
        indexes: List<Int>,
    ): Set<Int> {
        require(indexes.isNotEmpty() && indexes.size <= size && indexes.all { it in 0 until size })
        return indexes.toSet().also { require(it.size == indexes.size) }
    }
}
