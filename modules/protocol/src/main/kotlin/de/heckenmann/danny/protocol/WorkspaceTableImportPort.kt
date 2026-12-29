/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import java.nio.file.Path

/** Maximum length of a managed table title. */
const val WORKSPACE_TABLE_NAME_LIMIT = 160

/** Validates the exact title used to create a managed table. */
fun isWorkspaceTableName(name: String): Boolean =
    name.length in 1..WORKSPACE_TABLE_NAME_LIMIT &&
        name == name.trim() &&
        name.none { it.isISOControl() || it == '/' || it == '\\' }

/** Private table previews and explicit, create-only publication. */
interface WorkspaceTableImportPort {
    /** Previews a managed table or workbook without changing it. */
    fun previewManagedTable(id: String): WorkspaceTableImportPreview

    /** Previews a file from an existing permitted grant and a path relative to that grant. */
    fun previewGrantedTable(
        grantId: String,
        relativePath: String,
    ): WorkspaceTableImportPreview

    /** Streams a locally selected table or workbook into private staging. */
    suspend fun previewLocalTable(path: Path): WorkspaceTableImportPreview

    /** Replaces a workbook preview with a new one for the chosen sheet. */
    fun selectTableImportSheet(
        previewId: String,
        sheetName: String,
    ): WorkspaceTableImportPreview

    /** Creates a distinct managed table from this preview. */
    fun confirmTableImport(
        previewId: String,
        name: String,
    ): WorkspaceTableEntry

    /** Discards the preview without creating a table. */
    fun cancelTableImport(previewId: String)
}

/** A bounded sample and full source dimensions; [id] authorizes one subsequent confirmation. */
data class WorkspaceTableImportPreview(
    /** Opaque, short-lived preview identifier. */
    val id: String,
    /** Total rows, excluding headings. */
    val rowCount: Int,
    /** Total columns. */
    val columnCount: Int,
    /** Sampled headings. */
    val headers: List<String>,
    /** Sampled rows, containing literal display values only. */
    val rows: List<List<String>>,
    /** Available worksheet names when the source is a workbook. */
    val sheets: List<String> = emptyList(),
    /** Worksheet currently represented in the sample. */
    val selectedSheet: String? = null,
    /** Explicit limitations for this selected conversion. */
    val warnings: List<String> = emptyList(),
)
