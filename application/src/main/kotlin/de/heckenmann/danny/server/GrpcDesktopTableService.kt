/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import de.heckenmann.danny.protocol.WorkspaceTableExportFormat
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.toDesktopRpcFailure
import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableContent
import de.heckenmann.danny.protocol.v1.DesktopTableDelete
import de.heckenmann.danny.protocol.v1.DesktopTableDeleted
import de.heckenmann.danny.protocol.v1.DesktopTableEntry
import de.heckenmann.danny.protocol.v1.DesktopTableExport
import de.heckenmann.danny.protocol.v1.DesktopTableExportFormat
import de.heckenmann.danny.protocol.v1.DesktopTableExported
import de.heckenmann.danny.protocol.v1.DesktopTableFormat
import de.heckenmann.danny.protocol.v1.DesktopTableImportCancel
import de.heckenmann.danny.protocol.v1.DesktopTableImportCancelled
import de.heckenmann.danny.protocol.v1.DesktopTableImportConfirm
import de.heckenmann.danny.protocol.v1.DesktopTableImportGrantSource
import de.heckenmann.danny.protocol.v1.DesktopTableImportPreview
import de.heckenmann.danny.protocol.v1.DesktopTableImportSelectSheet
import de.heckenmann.danny.protocol.v1.DesktopTableImportUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopTableList
import de.heckenmann.danny.protocol.v1.DesktopTableListRequest
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopTableSnapshot
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAborted
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAck
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadTicket
import de.heckenmann.danny.table.GrantedTableImportSources
import de.heckenmann.danny.table.NativeTableImports
import de.heckenmann.danny.table.StaleWorkspaceTableException
import de.heckenmann.danny.table.TableColumn
import de.heckenmann.danny.table.TableDocument
import de.heckenmann.danny.table.WorkspaceTableService
import de.heckenmann.danny.table.WorkspaceTableSnapshot
import io.grpc.Status
import io.grpc.stub.StreamObserver
import org.springframework.stereotype.Component
import de.heckenmann.danny.protocol.v1.DesktopTableCellPosition as RpcTableCellPosition

/** Uses the same checked managed file service for desktop saves as for model edits. */
@Component
internal class GrpcDesktopTableService(
    private val tables: WorkspaceTableService,
    private val imports: NativeTableImports,
    private val grantedImports: GrantedTableImportSources,
) : DesktopTableServiceGrpc.DesktopTableServiceImplBase(),
    DesktopOnlyGrpcService {
    override fun listTables(
        request: DesktopTableListRequest,
        responseObserver: StreamObserver<DesktopTableList>,
    ) = respond(responseObserver) {
        val offset = request.offset
        require(offset >= 0)
        val all = tables.list()
        val page = all.drop(offset).take(PAGE_SIZE)
        DesktopTableList
            .newBuilder()
            .addAllEntries(
                page.map {
                    DesktopTableEntry
                        .newBuilder()
                        .setId(it.id)
                        .setFileName(it.relativePath.substringAfterLast('/'))
                        .build()
                },
            ).apply { if (offset.toLong() + page.size < all.size) nextOffset = offset + page.size }
            .build()
    }

    override fun openTable(
        request: DesktopTableOpen,
        responseObserver: StreamObserver<DesktopTableSnapshot>,
    ) = respond(responseObserver) { encode(tables.snapshot(request.id)) }

    override fun saveTable(
        request: DesktopTableSave,
        responseObserver: StreamObserver<DesktopTableSnapshot>,
    ) = respond(responseObserver) {
        require(request.hasContent())
        require(request.id.isBlank() == request.expectedRevision.isBlank())
        val content = request.content
        val draft =
            TableDocument(
                content.name,
                content.columnsList.map { TableColumn(it.name, it.typeHint.takeIf { _ -> it.hasTypeHint() }) },
                content.rowsList.map { it.cellsList.toList() },
            )
        val id = request.id
        if (id.isBlank()) {
            if (content.format == DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS) {
                val created = tables.createOds(draft)
                encode(created.id, checkNotNull(created.sha256), draft, WorkspaceTableFormat.ODS)
            } else {
                val created = tables.create(draft)
                encode(created.id, checkNotNull(created.sha256), draft, WorkspaceTableFormat.DANNY)
            }
        } else {
            tables.edit(id, request.expectedRevision) { draft }
            encode(tables.snapshot(id))
        }
    }

    override fun deleteTable(
        request: DesktopTableDelete,
        responseObserver: StreamObserver<DesktopTableDeleted>,
    ) = respond(responseObserver) {
        require(request.id.isNotBlank() && request.expectedRevision.isNotBlank())
        if (!tables.delete(request.id, request.expectedRevision)) throw StaleWorkspaceTableException()
        DesktopTableDeleted.getDefaultInstance()
    }

    override fun exportTable(
        request: DesktopTableExport,
        responseObserver: StreamObserver<DesktopTableExported>,
    ) = respond(responseObserver) {
        require(request.id.isNotBlank() && request.expectedRevision.isNotBlank())
        val format =
            when (request.format) {
                DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_CSV -> WorkspaceTableExportFormat.CSV
                DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_MARKDOWN -> WorkspaceTableExportFormat.MARKDOWN
                else -> throw IllegalArgumentException("Invalid table export format.")
            }
        val record = tables.export(request.id, request.expectedRevision, format)
        DesktopTableExported
            .newBuilder()
            .setId(record.id)
            .setRelativePath(record.relativePath)
            .build()
    }

    // The embedded desktop endpoint is the same trust boundary used to open managed tables.
    // The lease owner is server-assigned; no identity or shared-folder path comes from the client.
    override fun previewManagedTableImport(
        request: DesktopTableOpen,
        responseObserver: StreamObserver<DesktopTableImportPreview>,
    ) = respond(responseObserver) {
        require(request.id.isNotBlank())
        preview(imports.previewManaged(IMPORT_OWNER, request.id))
    }

    override fun previewGrantedTableImport(
        request: DesktopTableImportGrantSource,
        responseObserver: StreamObserver<DesktopTableImportPreview>,
    ) = respond(responseObserver) {
        preview(grantedImports.open(IMPORT_OWNER, request.grantId, request.relativePath))
    }

    private fun preview(id: String): DesktopTableImportPreview {
        val sample = imports.inspect(IMPORT_OWNER, id)
        return DesktopTableImportPreview
            .newBuilder()
            .setId(id)
            .setRowCount(sample.rows)
            .setColumnCount(sample.columns)
            .addAllHeaders(sample.headers)
            .addAllRows(sample.cells.map { DesktopTableRow.newBuilder().addAllCells(it).build() })
            .apply {
                sample.sheets?.let {
                    addAllSheetNames(it.names)
                    it.selected?.let { name -> selectedSheet = name }
                    addAllWarnings(it.warnings)
                }
            }.build()
    }

    override fun beginTableImportUpload(
        request: DesktopTableImportUploadBegin,
        responseObserver: StreamObserver<DesktopWorkspaceUploadTicket>,
    ) = respond(responseObserver) {
        DesktopWorkspaceUploadTicket.newBuilder().setSessionId(imports.begin(IMPORT_OWNER, request.sizeBytes)).build()
    }

    override fun appendTableImportUpload(
        request: DesktopWorkspaceUploadChunk,
        responseObserver: StreamObserver<DesktopWorkspaceUploadAck>,
    ) = respond(responseObserver) {
        require(request.contents.size() in 1..MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)
        val offset = imports.append(IMPORT_OWNER, request.sessionId, request.offset, request.contents.toByteArray())
        DesktopWorkspaceUploadAck.newBuilder().setNextOffset(offset).build()
    }

    override fun finishTableImportUpload(
        request: DesktopWorkspaceUploadFinish,
        responseObserver: StreamObserver<DesktopTableImportPreview>,
    ) = respond(responseObserver) {
        require(request.hasSha256() && request.sha256.size() == SHA256_BYTES)
        preview(imports.finish(IMPORT_OWNER, request.sessionId, request.sha256.toByteArray()))
    }

    override fun abortTableImportUpload(
        request: DesktopWorkspaceUploadAbort,
        responseObserver: StreamObserver<DesktopWorkspaceUploadAborted>,
    ) = respond(responseObserver) {
        imports.abort(IMPORT_OWNER, request.sessionId)
        DesktopWorkspaceUploadAborted.getDefaultInstance()
    }

    override fun selectTableImportSheet(
        request: DesktopTableImportSelectSheet,
        responseObserver: StreamObserver<DesktopTableImportPreview>,
    ) = respond(responseObserver) {
        preview(imports.selectSheet(IMPORT_OWNER, request.previewId, request.sheetName))
    }

    override fun confirmTableImport(
        request: DesktopTableImportConfirm,
        responseObserver: StreamObserver<DesktopTableEntry>,
    ) = respond(responseObserver) {
        val record = imports.confirm(IMPORT_OWNER, request.previewId, request.name)
        DesktopTableEntry
            .newBuilder()
            .setId(record.id)
            .setFileName(record.relativePath.substringAfterLast('/'))
            .build()
    }

    override fun cancelTableImport(
        request: DesktopTableImportCancel,
        responseObserver: StreamObserver<DesktopTableImportCancelled>,
    ) = respond(responseObserver) {
        imports.cancel(IMPORT_OWNER, request.previewId)
        DesktopTableImportCancelled.getDefaultInstance()
    }

    private fun encode(snapshot: WorkspaceTableSnapshot): DesktopTableSnapshot =
        encode(
            snapshot.record.id,
            snapshot.revision,
            snapshot.document,
            if (snapshot.ods == null) WorkspaceTableFormat.DANNY else WorkspaceTableFormat.ODS,
            snapshot.readOnlyCells,
        )

    private fun encode(
        id: String,
        revision: String,
        table: TableDocument,
        format: WorkspaceTableFormat,
        readOnlyCells: Set<WorkspaceTableCellPosition> = emptySet(),
    ): DesktopTableSnapshot =
        DesktopTableSnapshot
            .newBuilder()
            .setId(id)
            .setRevision(revision)
            .setContent(
                DesktopTableContent
                    .newBuilder()
                    .setName(table.name)
                    .setFormat(
                        when (format) {
                            WorkspaceTableFormat.DANNY -> DesktopTableFormat.DESKTOP_TABLE_FORMAT_DANNY
                            WorkspaceTableFormat.ODS -> DesktopTableFormat.DESKTOP_TABLE_FORMAT_ODS
                        },
                    ).addAllColumns(
                        table.columns.map { column ->
                            DesktopTableColumn
                                .newBuilder()
                                .setName(column.name)
                                .apply { column.typeHint?.let { typeHint = it } }
                                .build()
                        },
                    ).addAllRows(table.rows.map { DesktopTableRow.newBuilder().addAllCells(it).build() })
                    .addAllReadOnlyCells(
                        readOnlyCells.map { cell ->
                            RpcTableCellPosition
                                .newBuilder()
                                .setRow(cell.row)
                                .setColumn(cell.column)
                                .build()
                        },
                    ),
            ).build()

    private fun <T> respond(
        observer: StreamObserver<T>,
        operation: () -> T,
    ) {
        val result =
            try {
                operation()
            } catch (failure: Exception) {
                val conflict = failure is StaleWorkspaceTableException || failure.message?.startsWith("WRITE_CONFLICT:") == true
                observer.onError(
                    if (conflict) {
                        Status.ABORTED.withDescription("The table changed; reopen it and try again.").asRuntimeException()
                    } else {
                        failure.toDesktopRpcFailure()
                    },
                )
                return
            }
        observer.onNext(result)
        observer.onCompleted()
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val SHA256_BYTES = 32
        const val IMPORT_OWNER = "embedded-desktop"
    }
}
