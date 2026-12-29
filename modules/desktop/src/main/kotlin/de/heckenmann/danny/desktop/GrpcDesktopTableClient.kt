/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableEntry
import de.heckenmann.danny.protocol.WorkspaceTableExportFormat
import de.heckenmann.danny.protocol.WorkspaceTableExported
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTablePage
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableContent
import de.heckenmann.danny.protocol.v1.DesktopTableDelete
import de.heckenmann.danny.protocol.v1.DesktopTableExport
import de.heckenmann.danny.protocol.v1.DesktopTableExportFormat
import de.heckenmann.danny.protocol.v1.DesktopTableListRequest
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopTableSnapshot
import io.grpc.Channel
import java.util.concurrent.TimeUnit
import de.heckenmann.danny.protocol.v1.DesktopTableCellPosition as RpcTableCellPosition
import de.heckenmann.danny.protocol.v1.DesktopTableFormat as RpcTableFormat

/** Desktop transport for typed table drafts; no direct access to the workspace filesystem. */
internal class GrpcDesktopTableClient(
    channel: Channel,
) : WorkspaceTablePort {
    private val blocking = DesktopTableServiceGrpc.newBlockingStub(channel)

    override fun list(offset: Int): WorkspaceTablePage {
        require(offset >= 0)
        val page = stub().listTables(DesktopTableListRequest.newBuilder().setOffset(offset).build())
        return WorkspaceTablePage(
            page.entriesList.map { WorkspaceTableEntry(it.id, it.fileName) },
            page.nextOffset.takeIf { page.hasNextOffset() },
        )
    }

    override fun open(id: String): WorkspaceTableView = decode(stub().openTable(DesktopTableOpen.newBuilder().setId(id).build()))

    override fun save(
        id: String?,
        expectedRevision: String?,
        content: WorkspaceTableContent,
    ): WorkspaceTableView =
        decode(
            stub().saveTable(
                DesktopTableSave
                    .newBuilder()
                    .setId(id.orEmpty())
                    .setExpectedRevision(expectedRevision.orEmpty())
                    .setContent(
                        DesktopTableContent
                            .newBuilder()
                            .setName(content.name)
                            .setFormat(
                                when (content.format) {
                                    WorkspaceTableFormat.DANNY -> RpcTableFormat.DESKTOP_TABLE_FORMAT_DANNY
                                    WorkspaceTableFormat.ODS -> RpcTableFormat.DESKTOP_TABLE_FORMAT_ODS
                                },
                            ).addAllColumns(
                                content.columns.map { column ->
                                    DesktopTableColumn
                                        .newBuilder()
                                        .setName(column.name)
                                        .apply { column.typeHint?.let { typeHint = it } }
                                        .build()
                                },
                            ).addAllRows(content.rows.map { DesktopTableRow.newBuilder().addAllCells(it).build() })
                            .addAllReadOnlyCells(
                                content.readOnlyCells.map { cell ->
                                    RpcTableCellPosition
                                        .newBuilder()
                                        .setRow(cell.row)
                                        .setColumn(cell.column)
                                        .build()
                                },
                            ),
                    ).build(),
            ),
        )

    override fun delete(
        id: String,
        expectedRevision: String,
    ) {
        stub().deleteTable(
            DesktopTableDelete
                .newBuilder()
                .setId(id)
                .setExpectedRevision(expectedRevision)
                .build(),
        )
    }

    override fun export(
        id: String,
        expectedRevision: String,
        format: WorkspaceTableExportFormat,
    ): WorkspaceTableExported {
        val rpcFormat =
            when (format) {
                WorkspaceTableExportFormat.CSV -> DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_CSV
                WorkspaceTableExportFormat.MARKDOWN -> DesktopTableExportFormat.DESKTOP_TABLE_EXPORT_FORMAT_MARKDOWN
            }
        val request =
            DesktopTableExport
                .newBuilder()
                .setId(id)
                .setExpectedRevision(expectedRevision)
                .setFormat(rpcFormat)
                .build()
        val result = stub().exportTable(request)
        return WorkspaceTableExported(result.id, result.relativePath)
    }

    private fun stub(): DesktopTableServiceGrpc.DesktopTableServiceBlockingStub = blocking.withDeadlineAfter(30, TimeUnit.SECONDS)

    private fun decode(snapshot: DesktopTableSnapshot): WorkspaceTableView =
        WorkspaceTableView(
            snapshot.id,
            snapshot.revision,
            WorkspaceTableContent(
                snapshot.content.name,
                snapshot.content.columnsList.map { WorkspaceTableColumn(it.name, it.typeHint.takeIf { _ -> it.hasTypeHint() }) },
                snapshot.content.rowsList.map { it.cellsList.toList() },
                when (snapshot.content.format) {
                    RpcTableFormat.DESKTOP_TABLE_FORMAT_ODS -> WorkspaceTableFormat.ODS
                    else -> WorkspaceTableFormat.DANNY
                },
                snapshot.content.readOnlyCellsList.map { WorkspaceTableCellPosition(it.row, it.column) },
            ),
        )
}
