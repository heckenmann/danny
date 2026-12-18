/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.CancellationTokenImpl
import de.heckenmann.danny.protocol.ClientDataRequestPort
import de.heckenmann.danny.protocol.ClientRuntimeSnapshot
import de.heckenmann.danny.protocol.ConversationClearResult
import de.heckenmann.danny.protocol.ConversationCompletionEvent
import de.heckenmann.danny.protocol.ConversationHistoryPage
import de.heckenmann.danny.protocol.ConversationMessage
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamResult
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.protocol.ConversationSuggestionPort
import de.heckenmann.danny.protocol.ConversationSuggestionRequest
import de.heckenmann.danny.protocol.ConversationSuggestionResult
import de.heckenmann.danny.protocol.ProtocolErrorCategory
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.UserFacingError
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopConversationService
import io.grpc.StatusRuntimeException
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises the conversation port through a live same-process gRPC server, with no external providers. */
class GrpcDesktopConversationClientTest {
    @Test
    fun `history streaming requested diagnostics reset and cancellation stay on gRPC`(): Unit =
        runBlocking {
            val conversation = mockk<ConversationPort>()
            val suggestions = mockk<ConversationSuggestionPort>()
            val assistant = ConversationMessage("assistant", "Answer")
            val cancelledAssistant = ConversationMessage("assistant", "(cancelled)")
            val history = ConversationHistoryPage(listOf(assistant), 0, false)
            val snapshot = ClientRuntimeSnapshot(1, "OS", "1", "arch", 4, "27", "Vendor", "JVM", 1, 2, 3, null, null, null, null)
            val requesterCalls = AtomicInteger()
            val requester =
                object : ClientDataRequestPort {
                    override fun requestRuntimeSnapshot(): ClientRuntimeSnapshot {
                        requesterCalls.incrementAndGet()
                        return snapshot
                    }
                }
            val entered = CompletableDeferred<Unit>()
            val serverCancelled = CompletableDeferred<Unit>()
            val welcomePrepared = CompletableDeferred<Unit>()
            val error = UserFacingError(ProtocolErrorCategory.PROVIDER, "Provider issue", "User-safe details", true)
            val answerId = uuid()
            val suggestionRequest = ConversationSuggestionRequest(answerId)
            val suggestionResult = ConversationSuggestionResult(answerId, listOf("And then?"))
            val completion = ConversationCompletionEvent(answerId, null)
            val publishCompletion = CompletableFuture<(ConversationCompletionEvent) -> Unit>()
            val receivedCompletion = CompletableFuture<ConversationCompletionEvent>()
            val unsubscribed = CompletableFuture<Unit>()
            coEvery { suggestions.generate(suggestionRequest, any()) } returns suggestionResult
            every { suggestions.addCompletionListener(any()) } answers {
                publishCompletion.complete(firstArg())
                AutoCloseable { unsubscribed.complete(Unit) }
            }
            coEvery { conversation.latest() } returns history
            coEvery { conversation.older(5) } throws ProtocolOperationException(error, IllegalStateException("private diagnostic"))
            coEvery { conversation.stream(any(), any(), any()) } coAnswers {
                val request = firstArg<ConversationStreamRequest>()
                val token = secondArg<CancellationToken>()
                val deliver = thirdArg<(ConversationStreamUpdate) -> Unit>()
                if (request.content == "hold") {
                    token.onCancelled { serverCancelled.complete(Unit) }
                    deliver(ConversationStreamUpdate(request.assistantEntryId, "partial"))
                    entered.complete(Unit)
                    serverCancelled.await()
                    deliver(ConversationStreamUpdate(request.assistantEntryId, " (cancelled)"))
                    return@coAnswers ConversationStreamResult(cancelledAssistant)
                }
                deliver(ConversationStreamUpdate(request.assistantEntryId, "Answer"))
                assertEquals(0, requesterCalls.get())
                assertEquals(snapshot, request.clientDataRequester?.requestRuntimeSnapshot())
                ConversationStreamResult(assistant)
            }
            coEvery { conversation.clearAndCreateWelcome(any()) } coAnswers {
                firstArg<suspend () -> Unit>()()
                welcomePrepared.complete(Unit)
                ConversationClearResult(warning = "Welcome fallback")
            }
            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(conversation),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopConversationService(conversation, suggestions),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val port = it.application.conversation
                        assertEquals(history, port.latest())
                        assertEquals(error, assertFailsWith<ProtocolOperationException> { port.older(5) }.error)
                        val chunks = mutableListOf<String>()
                        val sent = ConversationStreamRequest(uuid(), uuid(), "go", requester)
                        withTimeout(3_000) {
                            assertEquals(assistant, port.stream(sent, CancellationTokenImpl()) { chunks += it.textDelta }.assistantMessage)
                        }
                        assertEquals(listOf("Answer"), chunks)
                        assertEquals(1, requesterCalls.get())
                        assertEquals(
                            "Welcome fallback",
                            withTimeout(3_000) {
                                port.clearAndCreateWelcome { welcomePrepared.await() }.warning
                            },
                        )
                        val token = CancellationTokenImpl()
                        val cancelledChunks = mutableListOf<String>()
                        val pending =
                            async {
                                port.stream(ConversationStreamRequest(uuid(), uuid(), "hold"), token) { cancelledChunks += it.textDelta }
                            }
                        withTimeout(3_000) { entered.await() }
                        token.cancel()
                        assertEquals(cancelledAssistant, withTimeout(3_000) { pending.await() }.assistantMessage)
                        assertEquals(listOf("partial", " (cancelled)"), cancelledChunks)
                        assertEquals(1, requesterCalls.get())
                        val suggestionPort = it.application.conversationSuggestions
                        assertEquals(suggestionResult, suggestionPort.generate(suggestionRequest, CancellationTokenImpl()))
                        suggestionPort.addCompletionListener { value -> receivedCompletion.complete(value) }.use {
                            publishCompletion.get(3, TimeUnit.SECONDS)(completion)
                            assertEquals(completion, receivedCompletion.get(3, TimeUnit.SECONDS))
                        }
                        unsubscribed.get(3, TimeUnit.SECONDS)
                        port
                    }
                assertFailsWith<StatusRuntimeException> { ui.latest() }
            }
        }

    private fun uuid() = UUID.randomUUID().toString()
}
