/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Toolkit-neutral desktop access to managed table files by opaque ID. */
interface WorkspaceTablePort {
    /** Lists a bounded page in workspace order. */
    fun list(offset: Int = 0): WorkspaceTablePage

    /** Reads one complete editable document and its current revision. */
    fun open(id: String): WorkspaceTableView

    /** Creates a document when [id] and [expectedRevision] are absent; otherwise replaces exactly that revision. */
    fun save(
        id: String?,
        expectedRevision: String?,
        content: WorkspaceTableContent,
    ): WorkspaceTableView

    /** Removes the table only when the caller's confirmed revision is still current. */
    fun delete(
        id: String,
        expectedRevision: String,
    )

    /** Writes a non-overwriting workspace copy from exactly one saved table revision. */
    fun export(
        id: String,
        expectedRevision: String,
        format: WorkspaceTableExportFormat,
    ): WorkspaceTableExported
}

/** Supported plain-text formats for exporting desktop table documents. */
enum class WorkspaceTableExportFormat {
    CSV,
    MARKDOWN,
}

/** Native storage representation selected when creating a new table document. */
enum class WorkspaceTableFormat {
    DANNY,
    ODS,
}

/** The managed export file's stable ID and workspace-relative location. */
data class WorkspaceTableExported(
    /** Opaque ID of the new export file, not the source table. */
    val id: String,
    /** Location displayed to the user, relative to the managed workspace. */
    val relativePath: String,
)

/** A page of table identifiers, with an offset for the next page if one exists. */
data class WorkspaceTablePage(
    /** Managed tables included in this response, in workspace order. */
    val entries: List<WorkspaceTableEntry>,
    /** Resume offset for the next page, or null when the listing is complete. */
    val nextOffset: Int?,
)

/** The stable managed file identifier and its file name for the table chooser. */
data class WorkspaceTableEntry(
    /** Opaque managed file ID used by open, save, and delete. */
    val id: String,
    /** Stored filename shown in the chooser before the document is opened. */
    val fileName: String,
)

/** The persisted content and corresponding immutable write revision. */
data class WorkspaceTableView(
    /** Opaque managed file ID for all mutations to this document. */
    val id: String,
    /** Digest of the exact saved bytes used to reject stale mutations. */
    val revision: String,
    /** Editable content decoded from the saved revision. */
    val content: WorkspaceTableContent,
)

/** One table draft; each row contains one text value per ordered column. */
data class WorkspaceTableContent(
    /** Human-readable table title, independent of the managed filename. */
    val name: String,
    /** Ordered headings that define the width of every row. */
    val columns: List<WorkspaceTableColumn>,
    /** Rows in saved order; each row holds exactly one value per column. */
    val rows: List<List<String>>,
    /** Storage format used only when creating a new document; existing documents keep their format. */
    val format: WorkspaceTableFormat = WorkspaceTableFormat.DANNY,
    /** Cells protected because the source workbook contains a formula or merged-cell coverage there. */
    val readOnlyCells: List<WorkspaceTableCellPosition> = emptyList(),
)

/** A named column with an optional display hint and no evaluation behavior. */
data class WorkspaceTableColumn(
    /** Unique visible heading used to distinguish this column. */
    val name: String,
    /** Optional display suggestion; the cells remain literal text. */
    val typeHint: String?,
)

/** A cell whose original ODS feature cannot be edited without losing workbook semantics. */
data class WorkspaceTableCellPosition(
    /** Zero-based source row index. */
    val row: Int,
    /** Zero-based source column index. */
    val column: Int,
)
