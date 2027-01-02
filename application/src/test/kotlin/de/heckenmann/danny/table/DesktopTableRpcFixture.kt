/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table
import de.heckenmann.danny.protocol.v1.DesktopTableColumn
import de.heckenmann.danny.protocol.v1.DesktopTableContent
import de.heckenmann.danny.protocol.v1.DesktopTableRow
import de.heckenmann.danny.protocol.v1.DesktopTableServiceGrpc
import de.heckenmann.danny.server.GrpcDesktopTableService
import de.heckenmann.danny.server.LocalClientDirectoryGrantAdministrationPort
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import de.heckenmann.danny.workspace.DirectoryGrantService
import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal fun withTableRpc(
    root: Path,
    exercise: (DesktopTableServiceGrpc.DesktopTableServiceBlockingStub, WorkspaceFileService, WorkspaceTableService) -> Unit,
) = withTableRpcAndGrants(root) { rpc, files, tables, _, _ -> exercise(rpc, files, tables) }

internal fun withTableRpcAndGrants(
    root: Path,
    events: WorkspaceFileActivityEventBus? = null,
    exercise: (
        DesktopTableServiceGrpc.DesktopTableServiceBlockingStub,
        WorkspaceFileService,
        WorkspaceTableService,
        DirectoryGrantService,
        LocalClientDirectoryGrantAdministrationPort,
    ) -> Unit,
) {
    val databasePath = Files.createDirectory(root.resolve("profile")).resolve("tables.db").toString()
    KnowledgeDbTestFactory.create(databasePath).use { database ->
        val files = WorkspaceFileService(database.workspaceFileStore, databasePath, activityEvents = events)
        val tables = WorkspaceTableService(files)
        val imports = NativeTableImports(root, tables)
        val capabilities = ClientDirectoryCapabilityRegistry { "local-desktop" }
        val policy = DannyProtectedDirectoryPolicy(databasePath)
        val grants = DirectoryGrantService(database.directoryGrantStore, capabilities, policy)
        val grantedImports = GrantedTableImportSources(grants, capabilities, imports)
        val address = InProcessServerBuilder.generateName()
        val server =
            InProcessServerBuilder
                .forName(
                    address,
                ).directExecutor()
                .addService(GrpcDesktopTableService(tables, imports, grantedImports))
                .build()
                .start()
        val channel = InProcessChannelBuilder.forName(address).directExecutor().build()
        try {
            val rpc = DesktopTableServiceGrpc.newBlockingStub(channel).withDeadlineAfter(10, TimeUnit.SECONDS)
            exercise(rpc, files, tables, grants, LocalClientDirectoryGrantAdministrationPort(capabilities, policy))
        } finally {
            channel.shutdownNow()
            server.shutdownNow()
            imports.close()
        }
    }
}

internal fun deskDraft(value: String): DesktopTableContent =
    DesktopTableContent
        .newBuilder()
        .setName("Plan")
        .addColumns(DesktopTableColumn.newBuilder().setName("Task"))
        .addRows(DesktopTableRow.newBuilder().addCells(value))
        .build()
