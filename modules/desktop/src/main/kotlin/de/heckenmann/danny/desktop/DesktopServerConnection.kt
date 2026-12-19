/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.MAX_CONVERSATION_TEXT_BYTES
import de.heckenmann.danny.protocol.v1.ClientFrame
import de.heckenmann.danny.protocol.v1.DannySessionServiceGrpc
import de.heckenmann.danny.protocol.v1.ServerFrame
import io.grpc.ManagedChannel
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.stub.StreamObserver
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Endpoint selected before the desktop contacts a Danny server. */
sealed interface DesktopServerEndpoint {
    /** Local, same-JVM transport that does not expose a TCP listener. */
    data class LocalInProcess(
        /** Name used to pair the in-process client channel with its server. */
        val name: String,
    ) : DesktopServerEndpoint

    /** Parsed legacy bookmark value; never opens a connection. */
    data class RemoteTls(
        /** Host parsed from the retained legacy TLS address. */
        val host: String,
        /** Port parsed from the retained legacy TLS address. */
        val port: Int,
    ) : DesktopServerEndpoint
}

/** Owns the client channel and generated gRPC session stub for one desktop connection. */
class DesktopServerConnection(
    endpoint: DesktopServerEndpoint.LocalInProcess,
) : AutoCloseable {
    private val channel: ManagedChannel =
        InProcessChannelBuilder
            .forName(endpoint.name)
            .directExecutor()
            .build()

    /** Opens the bidirectional session stream. */
    fun openSession(responseObserver: StreamObserver<ServerFrame>): StreamObserver<ClientFrame> =
        DannySessionServiceGrpc.newStub(channel).openSession(responseObserver)

    /** Opens a protocol session and sends the mandatory version handshake. */
    fun openReadySession(observer: StreamObserver<ServerFrame>): DesktopServerSession {
        val session = DesktopServerSession(openSession(observer))
        session.sendHello()
        return session
    }

    override fun close() {
        channel.shutdownNow()
    }
}

/** Client-side operations for one negotiated Danny protocol session. */
class DesktopServerSession internal constructor(
    private val requestObserver: StreamObserver<ClientFrame>,
    private val sessionId: String = UUID.randomUUID().toString(),
) : AutoCloseable {
    private val requestSequence = AtomicLong()

    /** Sends the protocol version and asks the server for its initial snapshot. */
    fun sendHello() {
        requestObserver.onNext(
            ClientFrame
                .newBuilder()
                .setSessionId(sessionId)
                .setClientRevision(requestSequence.incrementAndGet())
                .setHello(
                    de.heckenmann.danny.protocol.v1.Hello
                        .newBuilder()
                        .setProtocolVersion(de.heckenmann.danny.protocol.ProtocolVersion.CURRENT)
                        .setClientName("danny-desktop")
                        .build(),
                ).build(),
        )
    }

    /** Sends a user chat request and returns its generated request identifier. */
    fun sendChat(content: String): String {
        require(content.isNotBlank()) { "Chat content must not be blank" }
        require(content.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_CONVERSATION_TEXT_BYTES) { "Chat content is too large" }
        val requestId = UUID.randomUUID().toString()
        val userEntryId = UUID.randomUUID().toString()
        requestObserver.onNext(
            ClientFrame
                .newBuilder()
                .setSessionId(sessionId)
                .setRequestId(requestId)
                .setClientRevision(requestSequence.incrementAndGet())
                .setChatRequest(
                    de.heckenmann.danny.protocol.v1.ChatRequest
                        .newBuilder()
                        .setContent(content)
                        .setUserEntryId(userEntryId)
                        .setAssistantEntryId(requestId)
                        .build(),
                ).build(),
        )
        return requestId
    }

    /** Cancels the currently active request. */
    fun cancel(
        requestId: String,
        reason: String = "Cancelled by desktop",
    ) {
        requestObserver.onNext(
            ClientFrame
                .newBuilder()
                .setSessionId(sessionId)
                .setRequestId(requestId)
                .setClientRevision(requestSequence.incrementAndGet())
                .setCancelRequest(
                    de.heckenmann.danny.protocol.v1.CancelRequest
                        .newBuilder()
                        .setReason(reason)
                        .build(),
                ).build(),
        )
    }

    override fun close() {
        requestObserver.onCompleted()
    }
}
