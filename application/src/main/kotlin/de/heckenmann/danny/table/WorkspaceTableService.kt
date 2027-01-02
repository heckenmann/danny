/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.TextFileWriteIntent
import de.heckenmann.danny.protocol.WorkspaceTableExportFormat
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.rangeSource
import de.heckenmann.danny.workspace.readCompleteBytes
import de.heckenmann.danny.workspace.textContentDigest
import org.springframework.stereotype.Service

/** Stores table documents using the same managed files and metadata as the rest of the workspace. */
@Service
internal class WorkspaceTableService(
    private val files: WorkspaceFileService,
) {
    /** Creates a new table with an independent file ID, without replacing an existing table of the same name. */
    fun create(table: TableDocument): WorkspaceFileRecord =
        files.createManagedFile(
            TABLE_DIRECTORY,
            "${table.name}.${TABLE_EXTENSION}",
            TableDocumentCodec.encode(table),
            TABLE_MIME_TYPE,
        )

    /** Creates a native ODS workbook without modifying any existing workspace file. */
    fun createOds(table: TableDocument): WorkspaceFileRecord {
        TableDocumentCodec.encode(table)
        return files.createManagedFile(
            TABLE_DIRECTORY,
            "${table.name}.$ODS_EXTENSION",
            OdsSpreadsheetDocumentCodec.create(table),
            ODS_MIME_TYPE,
        )
    }

    /** Lists managed table entries without reading unrelated files or disclosing their contents. */
    fun list(): List<WorkspaceFileRecord> = files.listFiles().filter(::isTable)

    /** Opens a persisted table by ID; edits or deletion outside this instance are not hidden by a content cache. */
    fun get(id: String): TableDocument = snapshot(id).document

    /** Loads a complete bounded revision, computed from the exact persisted bytes that are decoded. */
    fun snapshot(id: String): WorkspaceTableSnapshot {
        val record = requireTableRecord(id)
        require(isTable(record)) { "Workspace file is not a table." }
        val content =
            files.rangeSource(id).openFileRead().use { source ->
                require(source.sizeBytes in 1..MAX_TABLE_FILE_BYTES.toLong()) { "Invalid table size." }
                ByteArray(source.sizeBytes.toInt()).also { bytes ->
                    var offset = 0
                    while (offset < bytes.size) {
                        val count = minOf(bytes.size - offset, MAX_FILE_CONTENT_RANGE_BYTES)
                        val chunk = source.readRange(offset.toLong(), count)
                        require(chunk.size == count) { "Table changed while reading." }
                        chunk.copyInto(bytes, destinationOffset = offset)
                        offset += count
                    }
                }
            }
        require(requireTableRecord(id) == record) { "WRITE_CONFLICT: workspace record changed" }
        val revision = textContentDigest(content)
        return if (isOds(record)) {
            val ods = OdsSpreadsheetDocumentCodec.decode(content)
            WorkspaceTableSnapshot(record, ods.table, revision, ods, ods.readOnlyCells)
        } else {
            WorkspaceTableSnapshot(record, TableDocumentCodec.decode(content), revision, null, emptySet())
        }
    }

    // A listener can be reconciling the previous save when the desktop opens the next table.
    // Wait interruptibly only for the two metadata lookups, not while reading or decoding the workbook.
    private fun requireTableRecord(id: String): WorkspaceFileRecord = files.syncOperations.managedMutation { files.requireFile(id, null) }

    /** Identifies an existing managed import source without reading or hashing its contents. */
    fun requireImportSource(id: String): WorkspaceFileRecord = files.requireFileWithoutContent(id, null)

    /** Reads only bounded bytes from the managed file matching the observed record. */
    fun readImportSource(record: WorkspaceFileRecord): ByteArray {
        verifyImportIdentity(record)
        val bytes =
            files.rangeSource(record.id).openFileRead().use {
                it.readCompleteBytes(TableDocumentCodec.MAX_BYTES.toLong())
            }
        verifyImportIdentity(record)
        return bytes
    }

    private fun verifyImportIdentity(expected: WorkspaceFileRecord) {
        val current = requireImportSource(expected.id)
        if (current.relativePath != expected.relativePath) throw StaleWorkspaceTableException()
    }

    /** Updates cells atomically at the caller's observed revision; invalid indexes never publish a change. */
    fun update(
        id: String,
        expectedRevision: String,
        edits: List<WorkspaceTableCellInput>,
    ): String =
        edit(id, expectedRevision) { table ->
            require(edits.isNotEmpty() && edits.size <= MAX_EDITS) { "Provide between 1 and 200 cell edits." }
            require(edits.map { it.row to it.column }.distinct().size == edits.size) { "Duplicate table cell." }
            require(edits.all { it.row in table.rows.indices && it.column in table.columns.indices }) { "Invalid table cell." }
            val byRow = edits.groupBy(WorkspaceTableCellInput::row)
            val rows =
                table.rows.mapIndexed { index, cells ->
                    val rowEdits = byRow[index] ?: return@mapIndexed cells
                    cells.toMutableList().apply { rowEdits.forEach { this[it.column] = it.value } }
                }
            table.copy(rows = rows)
        }

    /** Applies a validated edit to the current document and publishes exactly one new revision. */
    fun edit(
        id: String,
        expectedRevision: String,
        transform: (TableDocument) -> TableDocument,
    ): String = editAndSnapshot(id, expectedRevision, transform).revision

    /** Build the save receipt from this publication, never from a second potentially competing read. */
    fun editAndSnapshot(
        id: String,
        expectedRevision: String,
        transform: (TableDocument) -> TableDocument,
    ): WorkspaceTableSnapshot {
        val current = snapshot(id)
        if (current.revision != expectedRevision) throw StaleWorkspaceTableException()
        val updated = transform(current.document)
        val validatedTableBytes = TableDocumentCodec.encode(updated)
        val revision = TextFileWriteIntent.Replace(expectedRevision)
        if (current.ods != null) {
            val bytes = OdsSpreadsheetDocumentCodec.replaceCells(current.ods.originalBytes, current.ods, updated)
            val ods = OdsSpreadsheetDocumentCodec.decode(bytes)
            val saved =
                files.writeOperations.saveStructuredBinary(
                    current.record,
                    bytes,
                    OdsSpreadsheetDocumentCodec.MAX_COMPRESSED_BYTES,
                    ODS_MIME_TYPE,
                    revision,
                )
            return WorkspaceTableSnapshot(saved, ods.table, checkNotNull(saved.sha256), ods, ods.readOnlyCells)
        }
        val saved =
            files.saveStructuredDocument(
                current.record,
                validatedTableBytes.decodeToString(),
                TableDocumentCodec.MAX_BYTES,
                revision,
            )
        return WorkspaceTableSnapshot(saved, updated, checkNotNull(saved.sha256), null, emptySet())
    }

    /** Deletes only a valid table at the revision the caller explicitly selected. */
    fun delete(
        id: String,
        expectedRevision: String,
    ): Boolean =
        files.deleteStructuredDocument(id) {
            val current = snapshot(id)
            if (current.revision != expectedRevision) throw StaleWorkspaceTableException()
            current.record
        }

    /** Publishes a new managed file from the exact selected table snapshot, never replacing an existing file. */
    fun export(
        id: String,
        expectedRevision: String,
        format: WorkspaceTableExportFormat,
    ): WorkspaceFileRecord {
        val current = snapshot(id)
        if (current.revision != expectedRevision) throw StaleWorkspaceTableException()
        val (renderer, extension, mimeType) =
            when (format) {
                WorkspaceTableExportFormat.CSV -> Triple("csv", "csv", "text/csv")
                WorkspaceTableExportFormat.MARKDOWN -> Triple("markdown", "md", "text/markdown")
            }
        return files.createManagedFile(
            EXPORT_DIRECTORY,
            "${current.document.name}.$extension",
            WorkspaceTableExport.renderFile(current.document, renderer),
            mimeType,
        )
    }

    private fun isTable(record: WorkspaceFileRecord): Boolean =
        record.relativePath.startsWith("$TABLE_DIRECTORY/") &&
            record.relativePath
                .substringAfter(
                    '/',
                ).let { '/' !in it && (it.endsWith(".$TABLE_EXTENSION") || it.endsWith(".$ODS_EXTENSION")) }

    private fun isOds(record: WorkspaceFileRecord): Boolean = record.relativePath.endsWith(".$ODS_EXTENSION", ignoreCase = true)

    private companion object {
        const val MAX_EDITS = 200
        const val TABLE_DIRECTORY = "tables"
        const val EXPORT_DIRECTORY = "exports"
        const val TABLE_EXTENSION = "table"
        const val ODS_EXTENSION = "ods"
        const val TABLE_MIME_TYPE = "application/vnd.danny.table+json"
        const val ODS_MIME_TYPE = "application/vnd.oasis.opendocument.spreadsheet"
        const val MAX_TABLE_FILE_BYTES = OdsSpreadsheetDocumentCodec.MAX_COMPRESSED_BYTES
    }
}

/** A persisted table, together with the file identity and content revision needed to edit it. */
internal data class WorkspaceTableSnapshot(
    /** Managed identity and metadata observed before and after the content read. */
    val record: WorkspaceFileRecord,
    /** Complete decoded table for this exact revision. */
    val document: TableDocument,
    /** Digest from the original persisted bytes, not a serialization of the decoded document. */
    val revision: String,
    /** ODS package retained for cell-level edits; null for native Danny table documents. */
    val ods: OdsSpreadsheetSnapshot?,
    /** Formula and covered cells that must remain unchanged in the ODS package. */
    val readOnlyCells: Set<de.heckenmann.danny.protocol.WorkspaceTableCellPosition>,
)

/** Indicates the caller needs to read a newer table revision before applying its edits. */
internal class StaleWorkspaceTableException : IllegalArgumentException("The selected table revision is no longer current.")
