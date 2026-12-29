/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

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
import de.heckenmann.danny.protocol.v1.DesktopTableList
import de.heckenmann.danny.protocol.v1.DesktopTableListRequest
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopTableSnapshot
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
                        .setFileName(it.originalName)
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
    }
}
