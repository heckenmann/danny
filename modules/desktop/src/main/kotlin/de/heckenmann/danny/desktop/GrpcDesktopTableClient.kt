/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import com.google.protobuf.ByteString
import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableEntry
import de.heckenmann.danny.protocol.WorkspaceTableExportFormat
import de.heckenmann.danny.protocol.WorkspaceTableExported
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.protocol.WorkspaceTableImportPreview
import de.heckenmann.danny.protocol.WorkspaceTablePage
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableContent
import de.heckenmann.danny.protocol.v1.DesktopTableDelete
import de.heckenmann.danny.protocol.v1.DesktopTableExport
import de.heckenmann.danny.protocol.v1.DesktopTableExportFormat
import de.heckenmann.danny.protocol.v1.DesktopTableImportCancel
import de.heckenmann.danny.protocol.v1.DesktopTableImportConfirm
import de.heckenmann.danny.protocol.v1.DesktopTableImportGrantSource
import de.heckenmann.danny.protocol.v1.DesktopTableImportPreview
import de.heckenmann.danny.protocol.v1.DesktopTableImportSelectSheet
import de.heckenmann.danny.protocol.v1.DesktopTableImportUploadBegin
import de.heckenmann.danny.protocol.v1.DesktopTableListRequest
import de.heckenmann.danny.protocol.v1.DesktopTableOpen
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableSave
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopTableSnapshot
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadAbort
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadChunk
import de.heckenmann.danny.protocol.v1.DesktopWorkspaceUploadFinish
import io.grpc.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import de.heckenmann.danny.protocol.v1.DesktopTableCellPosition as RpcTableCellPosition
import de.heckenmann.danny.protocol.v1.DesktopTableFormat as RpcTableFormat

/** Desktop transport for typed table drafts; no direct access to the workspace filesystem. */
internal class GrpcDesktopTableClient(
    channel: Channel,
) : WorkspaceTablePort,
    WorkspaceTableImportPort {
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

    override fun previewManagedTable(id: String): WorkspaceTableImportPreview =
        decodePreview(stub().previewManagedTableImport(DesktopTableOpen.newBuilder().setId(id).build()))

    override fun previewGrantedTable(
        grantId: String,
        relativePath: String,
    ): WorkspaceTableImportPreview =
        decodePreview(
            stub().previewGrantedTableImport(
                DesktopTableImportGrantSource
                    .newBuilder()
                    .setGrantId(grantId)
                    .setRelativePath(relativePath)
                    .build(),
            ),
        )

    override suspend fun previewLocalTable(path: Path): WorkspaceTableImportPreview =
        withContext(Dispatchers.IO) {
            require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "Select a regular table file." }
            FileChannel.open(path, READ, NOFOLLOW_LINKS).use { file ->
                val size = file.size()
                val digest = MessageDigest.getInstance("SHA-256")
                val bytes = ByteArray(MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)
                val buffer = ByteBuffer.wrap(bytes)
                ensureActive()
                val session = stub().beginTableImportUpload(DesktopTableImportUploadBegin.newBuilder().setSizeBytes(size).build())
                var previewId: String? = null
                try {
                    var offset = 0L
                    while (offset < size) {
                        ensureActive()
                        buffer.clear()
                        buffer.limit(minOf(bytes.size.toLong(), size - offset).toInt())
                        val count = file.read(buffer)
                        check(count > 0) { "The source file changed during import." }
                        digest.update(bytes, 0, count)
                        val request =
                            DesktopWorkspaceUploadChunk
                                .newBuilder()
                                .setSessionId(session.sessionId)
                                .setOffset(offset)
                                .setContents(ByteString.copyFrom(bytes, 0, count))
                                .build()
                        offset += count
                        check(stub().appendTableImportUpload(request).nextOffset == offset) {
                            "The server did not acknowledge the expected table upload offset."
                        }
                    }
                    check(file.size() == size) { "The source file changed during import." }
                    ensureActive()
                    val request =
                        DesktopWorkspaceUploadFinish
                            .newBuilder()
                            .setSessionId(session.sessionId)
                            .setSha256(ByteString.copyFrom(digest.digest()))
                            .build()
                    val preview = stub().finishTableImportUpload(request)
                    previewId = preview.id
                    ensureActive()
                    decodePreview(preview)
                } catch (failure: Exception) {
                    // Cleanup remains best effort if transport failed; the server also expires abandoned sessions.
                    try {
                        if (previewId != null) {
                            cancelTableImport(previewId)
                        } else {
                            stub().abortTableImportUpload(
                                DesktopWorkspaceUploadAbort.newBuilder().setSessionId(session.sessionId).build(),
                            )
                        }
                    } catch (_: Exception) {
                        // Preserve the original failure when cleanup cannot reach the server.
                    }
                    throw failure
                }
            }
        }

    override fun selectTableImportSheet(
        previewId: String,
        sheetName: String,
    ): WorkspaceTableImportPreview {
        val request =
            DesktopTableImportSelectSheet
                .newBuilder()
                .setPreviewId(previewId)
                .setSheetName(sheetName)
                .build()
        return decodePreview(stub().selectTableImportSheet(request))
    }

    override fun confirmTableImport(
        previewId: String,
        name: String,
    ): WorkspaceTableEntry {
        val request =
            DesktopTableImportConfirm
                .newBuilder()
                .setPreviewId(previewId)
                .setName(name)
                .build()
        val entry = stub().confirmTableImport(request)
        return WorkspaceTableEntry(entry.id, entry.fileName)
    }

    override fun cancelTableImport(previewId: String) {
        stub().cancelTableImport(DesktopTableImportCancel.newBuilder().setPreviewId(previewId).build())
    }

    private fun decodePreview(preview: DesktopTableImportPreview): WorkspaceTableImportPreview =
        WorkspaceTableImportPreview(
            preview.id,
            preview.rowCount,
            preview.columnCount,
            preview.headersList.toList(),
            preview.rowsList.map { it.cellsList.toList() },
            preview.sheetNamesList.toList(),
            preview.selectedSheet.takeIf { preview.hasSelectedSheet() },
            preview.warningsList.toList(),
        )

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
