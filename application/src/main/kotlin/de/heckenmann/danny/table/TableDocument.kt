/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/**
 * One column in a workspace table.
 *
 * @property name Display label, nonblank and unique within the document.
 * @property typeHint Optional display hint; all cells are still stored as text.
 */
@Serializable
internal data class TableColumn(
    val name: String,
    val typeHint: String? = null,
)

/**
 * The toolkit-neutral data stored in a versioned .table workspace file.
 *
 * @property version The schema version recorded on disk.
 * @property name The table's display name, independent of its workspace filename.
 * @property columns Ordered column definitions.
 * @property rows Ordered data rows, each with exactly one text cell for each column.
 */
@Serializable
internal data class TableDocument(
    val name: String,
    val columns: List<TableColumn>,
    val rows: List<List<String>>,
    @Required
    val version: Int = 1,
)
