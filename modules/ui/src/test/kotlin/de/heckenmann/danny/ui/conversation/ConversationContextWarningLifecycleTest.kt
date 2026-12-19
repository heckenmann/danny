/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation

import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ConversationMessage
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.ui.status.InFlightStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationContextWarningLifecycleTest {
    @Test
    fun `context reduction warning is cleared when the request finishes`() =
        runBlocking {
            val contextReduced = MutableStateFlow(false)
            val gateway =
                object : ConversationMessageGateway {
                    override suspend fun stream(
                        request: ConversationStreamRequest,
                        token: CancellationToken,
                        onChunk: (ConversationStreamUpdate) -> Unit,
                    ) {
                        onChunk(ConversationStreamUpdate("turn", "partial", contextReduced = true))
                        assertTrue(contextReduced.value)
                    }

                    override suspend fun currentHistory(): List<ConversationMessage> = emptyList()
                }

            executeSend(
                content = "question",
                messageGateway = gateway,
                inFlight = InFlightStateHolder(),
                onInputChange = {},
                onSendingChange = {},
                onStatusChange = {},
                onActiveTokenChange = {},
                onPendingUserMessageChange = {},
                onPendingUserEntryIdChange = {},
                onStreamingEntryIdChange = {},
                onStreamCompletion = {},
                streamingFlow = MutableStateFlow(""),
                contextReducedFlow = contextReduced,
            )

            assertFalse(contextReduced.value)
        }

    @Test
    fun `completed stream releases the foreground before history and ignores stale chunks`() = verifyStreamTermination()

    @Test
    fun `failed stream releases the foreground before history`() = verifyStreamTermination(IllegalStateException("Model failed"))

    @Test
    fun `cancelled stream releases the foreground before history`() = verifyStreamTermination(CancellationException("Cancelled"))

    @Test
    fun `timed out stream releases the foreground before history`() = verifyStreamTermination(TimeoutException("Timed out"))

    private fun verifyStreamTermination(failure: Exception? = null) =
        runBlocking {
            val historyStarted = CompletableDeferred<Unit>()
            val allowHistory = CompletableDeferred<Unit>()
            val streaming = MutableStateFlow("")
            val partial = ConversationMessage("assistant", "partial", id = "turn")
            val inFlight = InFlightStateHolder().also { it.markAgentStart("background") }
            var activeToken: CancellationToken? = null
            var staleChunk: ((ConversationStreamUpdate) -> Unit)? = null
            var appliedHistory: List<ConversationMessage>? = null
            val gateway =
                object : ConversationMessageGateway {
                    override suspend fun stream(
                        request: ConversationStreamRequest,
                        token: CancellationToken,
                        onChunk: (ConversationStreamUpdate) -> Unit,
                    ) {
                        assertNotNull(activeToken)
                        assertEquals(2, inFlight.state.value.totalActive)
                        staleChunk = onChunk
                        onChunk(ConversationStreamUpdate("turn", "partial"))
                        if (failure != null) throw failure
                    }

                    override suspend fun currentHistory(): List<ConversationMessage> {
                        historyStarted.complete(Unit)
                        allowHistory.await()
                        return listOf(partial)
                    }
                }
            val send =
                launch {
                    executeSend(
                        content = "question",
                        messageGateway = gateway,
                        inFlight = inFlight,
                        onInputChange = {},
                        onSendingChange = {},
                        onStatusChange = {},
                        onActiveTokenChange = { activeToken = it },
                        onPendingUserMessageChange = {},
                        onPendingUserEntryIdChange = {},
                        onStreamingEntryIdChange = {},
                        onStreamCompletion = { appliedHistory = it },
                        streamingFlow = streaming,
                    )
                }

            historyStarted.await()
            try {
                assertNull(activeToken)
                assertEquals(1, inFlight.state.value.totalActive)
                assertNull(appliedHistory)
                assertNotNull(staleChunk).invoke(ConversationStreamUpdate("turn", "ignored"))
                assertEquals("partial", streaming.value)
            } finally {
                allowHistory.complete(Unit)
            }
            send.join()
            assertEquals(listOf(partial), appliedHistory)
        }
}
