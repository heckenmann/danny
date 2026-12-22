/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.knowledge.DirectoryGrantRecord
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import de.heckenmann.danny.protocol.toDirectoryChanges
import de.heckenmann.danny.protocol.v1.DesktopDirectoryChangeBatch
import de.heckenmann.danny.protocol.v1.DesktopDirectoryGrantAdministrationServiceGrpc
import de.heckenmann.danny.protocol.v1.DesktopDirectoryWatchRequest
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.ClientDirectoryWatchIngress
import de.heckenmann.danny.workspace.DannyProtectedDirectoryPolicy
import de.heckenmann.danny.workspace.DirectoryWatchAdmission
import de.heckenmann.danny.workspace.DirectoryWatchConsumer
import de.heckenmann.danny.workspace.DirectoryWatchDispatcher
import de.heckenmann.danny.workspace.DirectoryWatchEventSource
import de.heckenmann.danny.workspace.DirectoryWatchSignal
import de.heckenmann.danny.workspace.ServerDirectoryWatchLifecycle
import de.heckenmann.danny.workspace.ServerDirectoryWatchLifecycleTest
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.StreamObserver
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Checks real local gRPC stream termination with a server-owned, read-only filesystem grant. */
class DesktopDirectoryWatchStreamsTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `native file creation crosses the live stream and revocation closes it`() {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val protected = Files.createDirectory(temp.resolve("protected")).toRealPath()
        val store = ServerDirectoryWatchLifecycleTest.MemoryStore()
        store.saveDirectoryGrant(
            DirectoryGrantRecord("grant", "Grant", root.toString(), "SERVER", "READ_ONLY", null, Instant.EPOCH, Instant.EPOCH),
        )
        val signal = DirectoryWatchSignal()
        val lifecycle = ServerDirectoryWatchLifecycle(store, DannyProtectedDirectoryPolicy(protected, emptySet()), signal)
        val client = ClientDirectoryWatchIngress(store, ClientDirectoryCapabilityRegistry(), signal)
        val source = DirectoryWatchEventSource(DirectoryWatchDispatcher(signal, lifecycle, client))
        val streams = DesktopDirectoryWatchStreams(source)
        val service =
            object : DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceImplBase() {
                override fun watchDirectoryChanges(
                    request: DesktopDirectoryWatchRequest,
                    responseObserver: StreamObserver<DesktopDirectoryChangeBatch>,
                ) = streams.open(request.grantId, responseObserver as ServerCallStreamObserver<DesktopDirectoryChangeBatch>)
            }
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
            lifecycle.restore()
            assertTrue(signal.await(5_000), "Server watch did not register the test root")
            assertEquals(DirectoryChangeKind.OVERFLOW, lifecycle.drain("grant").single().kind)
            source.start()
            val request = DesktopDirectoryWatchRequest.newBuilder().setGrantId("grant").build()
            val stub = DesktopDirectoryGrantAdministrationServiceGrpc.newBlockingStub(channel)
            val responses = stub.withDeadlineAfter(5, TimeUnit.SECONDS).watchDirectoryChanges(request)
            val initial = responses.next().toDirectoryChanges("grant").single()
            assertEquals(DirectoryChangeKind.OVERFLOW, initial.kind)
            val direct = ArrayBlockingQueue<List<DirectoryChangeEvent>>(4)
            val consumer =
                assertIs<DirectoryWatchAdmission.Accepted>(
                    source.subscribe("grant", DirectoryWatchConsumer({ true }, { check(direct.offer(it)) }, {})),
                )
            consumer.requestDrain()
            assertEquals(DirectoryChangeKind.OVERFLOW, assertNotNull(direct.poll(5, TimeUnit.SECONDS)).single().kind)
            Files.writeString(root.resolve("new.txt"), "fixture")
            val created =
                responses.asSequence().flatMap { it.toDirectoryChanges("grant") }.first { it.relativePath == "new.txt" }
            assertEquals(DirectoryChangeKind.CREATED, created.kind)
            assertEquals(created, assertNotNull(direct.poll(5, TimeUnit.SECONDS)).first { it.relativePath == "new.txt" })
            consumer.close()

            assertRevoked(store, lifecycle, responses, stub, request)
        } finally {
            channel.shutdownNow()
            server.shutdownNow()
            source.shutdown()
            lifecycle.shutdown()
        }
    }

    private fun assertRevoked(
        store: ServerDirectoryWatchLifecycleTest.MemoryStore,
        lifecycle: ServerDirectoryWatchLifecycle,
        responses: Iterator<DesktopDirectoryChangeBatch>,
        stub: DesktopDirectoryGrantAdministrationServiceGrpc.DesktopDirectoryGrantAdministrationServiceBlockingStub,
        request: DesktopDirectoryWatchRequest,
    ) {
        assertTrue(store.deleteDirectoryGrant("grant"))
        lifecycle.stop("grant")
        // An already-sent startup reconciliation or create-related notification may be buffered.
        val remaining = responses.asSequence().flatMap { it.toDirectoryChanges("grant") }.toList()
        assertTrue(remaining.all { it.relativePath == null || it.relativePath == "new.txt" })
        val error =
            assertFailsWith<StatusRuntimeException> {
                stub.withDeadlineAfter(5, TimeUnit.SECONDS).watchDirectoryChanges(request).hasNext()
            }
        assertEquals(Status.Code.PERMISSION_DENIED, error.status.code)
    }
}
