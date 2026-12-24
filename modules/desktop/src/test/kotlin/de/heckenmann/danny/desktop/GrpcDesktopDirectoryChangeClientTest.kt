/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserEntry
import de.heckenmann.danny.protocol.toDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopDirectoryWatchRequest
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryEntry
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryListing
import de.heckenmann.danny.protocol.v1.DesktopGrantedDirectoryRequest
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Runs the desktop Flow over a real local gRPC transport with a synthetic server. */
class GrpcDesktopDirectoryChangeClientTest {
    @Test
    fun `collecting one notification cancels the real gRPC stream`() =
        runBlocking {
            val canceled = CompletableDeferred<Unit>()
            val event = DirectoryChangeEvent("grant", "file.txt", DirectoryChangeKind.MODIFIED)
            withWatchServer(
                object : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase() {
                    override fun watchDirectoryChanges(
                        request: DesktopDirectoryWatchRequest,
                        responseObserver: StreamObserver<DesktopDirectoryChangeBatch>,
                    ) {
                        assertEquals(event.grantId, request.grantId)
                        (responseObserver as ServerCallStreamObserver<DesktopDirectoryChangeBatch>)
                            .setOnCancelHandler { canceled.complete(Unit) }
                        responseObserver.onNext(listOf(event).toDirectoryChangeBatch())
                    }
                },
            ) { client ->
                assertEquals(listOf(event), withTimeout(3_000) { client.watchDirectoryChanges("grant").first() })
                withTimeout(3_000) { canceled.await() }
            }
        }

    @Test
    fun `a response for another grant is rejected instead of being emitted`() =
        runBlocking {
            val event = DirectoryChangeEvent("other", "private.txt", DirectoryChangeKind.MODIFIED)
            withWatchServer(
                object : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase() {
                    override fun watchDirectoryChanges(
                        request: DesktopDirectoryWatchRequest,
                        responseObserver: StreamObserver<DesktopDirectoryChangeBatch>,
                    ) {
                        responseObserver.onNext(listOf(event).toDirectoryChangeBatch())
                        responseObserver.onCompleted()
                    }
                },
            ) { client ->
                assertFailsWith<IllegalArgumentException> { withTimeout(3_000) { client.watchDirectoryChanges("grant").toList() } }
            }
        }

    @Test
    fun `listing preserves grant-relative entries and rejects a different directory`() =
        runBlocking {
            withWatchServer(
                object : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase() {
                    override fun listGrantedDirectory(
                        request: DesktopGrantedDirectoryRequest,
                        responseObserver: StreamObserver<DesktopGrantedDirectoryListing>,
                    ) {
                        assertEquals("grant", request.grantId)
                        val entry =
                            DesktopGrantedDirectoryEntry
                                .newBuilder()
                                .setRelativePath("folder/file.txt")
                                .setSizeBytes(7)
                                .build()
                        responseObserver.onNext(DesktopGrantedDirectoryListing.newBuilder().addEntries(entry).build())
                        responseObserver.onCompleted()
                    }
                },
            ) { client ->
                assertEquals(
                    listOf(GrantedDirectoryBrowserEntry("folder/file.txt", false, 7)),
                    client.listGrantedDirectory("grant", "folder"),
                )
                assertFailsWith<IllegalArgumentException> { client.listGrantedDirectory("grant", "other") }
            }
        }

    private suspend fun withWatchServer(
        service: DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase,
        verify: suspend (GrpcDesktopDirectoryChangeClient) -> Unit,
    ) {
        val name = InProcessServerBuilder.generateName()
        val server =
            InProcessServerBuilder
                .forName(name)
                .directExecutor()
                .addService(service)
                .build()
                .start()
        val channel = InProcessChannelBuilder.forName(name).directExecutor().build()
        try {
            verify(GrpcDesktopDirectoryChangeClient(channel))
        } finally {
            channel.shutdownNow()
            server.shutdownNow()
        }
    }
}
