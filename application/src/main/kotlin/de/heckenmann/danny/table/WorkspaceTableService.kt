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

    /** Lists managed table entries without reading unrelated files or disclosing their contents. */
    fun list(): List<WorkspaceFileRecord> = files.listFiles().filter(::isTable)

    /** Opens a persisted table by ID; edits or deletion outside this instance are not hidden by a content cache. */
    fun get(id: String): TableDocument = snapshot(id).document

    /** Loads a complete bounded revision, computed from the exact persisted bytes that are decoded. */
    fun snapshot(id: String): WorkspaceTableSnapshot {
        val record = files.requireFile(id, null)
        require(isTable(record)) { "Workspace file is not a table." }
        val content =
            files.rangeSource(id).openFileRead().use { source ->
                require(source.sizeBytes in 1..TableDocumentCodec.MAX_BYTES.toLong()) { "Invalid table size." }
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
        require(files.requireFile(id, null) == record) { "WRITE_CONFLICT: workspace record changed" }
        return WorkspaceTableSnapshot(record, TableDocumentCodec.decode(content), textContentDigest(content))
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
    ): String {
        val current = snapshot(id)
        if (current.revision != expectedRevision) throw StaleWorkspaceTableException()
        val bytes = TableDocumentCodec.encode(transform(current.document))
        return checkNotNull(
            files
                .saveStructuredDocument(
                    current.record,
                    bytes.decodeToString(),
                    TableDocumentCodec.MAX_BYTES,
                    TextFileWriteIntent.Replace(expectedRevision),
                ).sha256,
        )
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
            record.relativePath.substringAfter('/').let { '/' !in it && it.endsWith(".$TABLE_EXTENSION") }

    private companion object {
        const val MAX_EDITS = 200
        const val TABLE_DIRECTORY = "tables"
        const val EXPORT_DIRECTORY = "exports"
        const val TABLE_EXTENSION = "table"
        const val TABLE_MIME_TYPE = "application/vnd.danny.table+json"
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
)

/** Indicates the caller needs to read a newer table revision before applying its edits. */
internal class StaleWorkspaceTableException : IllegalArgumentException("The selected table revision is no longer current.")
