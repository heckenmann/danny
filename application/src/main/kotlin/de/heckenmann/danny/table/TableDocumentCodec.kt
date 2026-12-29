/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.protocol.WORKSPACE_TABLE_NAME_LIMIT
import de.heckenmann.danny.protocol.isWorkspaceTableName
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Encodes and validates the bounded JSON representation of a workspace table. */
internal object TableDocumentCodec {
    const val MAX_BYTES = 2 * 1024 * 1024

    private const val VERSION = 1
    private const val MAX_HINT = 32
    const val MAX_COLUMNS = 128
    const val MAX_ROWS = 10_000
    const val MAX_CELLS = 100_000
    private const val MAX_CELL_LENGTH = 16_384
    private const val MAX_ROW_LENGTH = 32_768

    private val json = Json { encodeDefaults = true }

    /** Serializes a validated document to its on-disk UTF-8 bytes. */
    fun encode(table: TableDocument): ByteArray {
        validate(table)
        val bytes = json.encodeToString(table).encodeToByteArray()
        require(bytes.size <= MAX_BYTES) { "Table document exceeds its byte limit." }
        return bytes
    }

    /** Decodes a bounded document without silently accepting malformed UTF-8 or an unknown version. */
    fun decode(bytes: ByteArray): TableDocument {
        require(bytes.size <= MAX_BYTES) { "Table document exceeds its byte limit." }
        return json.decodeFromString<TableDocument>(bytes.decodeToString(throwOnInvalidSequence = true)).also(::validate)
    }

    private fun validate(table: TableDocument) {
        require(table.version == VERSION) { "Unsupported table document version." }
        require(isWorkspaceTableName(table.name)) { "Table name is invalid." }
        require(table.columns.size <= MAX_COLUMNS && table.rows.size <= MAX_ROWS) {
            "Table contains too many rows or columns."
        }
        require(table.rows.isEmpty() || table.columns.isNotEmpty()) { "A table with rows must have columns." }
        require(table.rows.size * table.columns.size <= MAX_CELLS) { "Table contains too many cells." }
        require(table.columns.all { validName(it.name) && (it.typeHint?.length ?: 0) <= MAX_HINT }) {
            "Table column name or type hint is invalid."
        }
        require(
            table.columns
                .map(TableColumn::name)
                .distinct()
                .size == table.columns.size,
        ) {
            "Table column names must be unique."
        }
        require(table.rows.all { it.size == table.columns.size }) { "Table rows must match the column count." }
        var characterCount = 0L
        table.rows.forEach { row ->
            require(row.sumOf(String::length) <= MAX_ROW_LENGTH) { "Table row exceeds its character limit." }
            row.forEach { cell ->
                require(cell.length <= MAX_CELL_LENGTH) { "Table cell exceeds its character limit." }
                characterCount += cell.length
                require(characterCount <= MAX_BYTES) { "Table document exceeds its byte limit." }
            }
        }
    }

    private fun validName(name: String): Boolean =
        name.length in 1..WORKSPACE_TABLE_NAME_LIMIT && name == name.trim() && name.none(Char::isISOControl)
}
