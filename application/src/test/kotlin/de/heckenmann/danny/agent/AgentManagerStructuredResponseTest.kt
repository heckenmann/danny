/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.conversation.ResponseTelemetryMetadata
import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.todo.TodoEventBus
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@de.heckenmann.danny.testsupport.DatabaseTest
class AgentManagerStructuredResponseTest {
    @Test
    fun `stream message persists accumulated reasoning summaries only when enabled`() =
        runBlocking {
            val db =
                de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
                    .create("jdbc:h2:mem:test")
            val provider = mockk<LLMProvider>(relaxed = true)
            every { provider.streamReactive(any<ChatRequestContext>()) } returns
                Flux.just(
                    ChatResponse(
                        model = "test",
                        message = Message("assistant", "answer"),
                        done = false,
                        providerTurn = ProviderTurnResponse("test", "answer", reasoning = "plan ", reasoningIsSummary = true),
                    ),
                    ChatResponse(
                        model = "test",
                        message = Message("assistant", ""),
                        done = true,
                        providerTurn =
                            ProviderTurnResponse(
                                "test",
                                "",
                                reasoning = "complete",
                                reasoningIsSummary = true,
                                finishReason = ProviderFinishReason.STOP,
                            ),
                    ),
                )
            val config = AppConfigBean(db)
            val manager = AgentManager(db, provider, AgentToolConfigService(db), ToolEventBus(), TodoEventBus(), config)

            manager.streamMessage(
                "hi",
                onChunk = {},
                userEntryId = "11111111-1111-4111-8111-111111111111",
                assistantEntryId = "22222222-2222-4222-8222-222222222222",
            )

            val telemetry = ResponseTelemetryMetadata.decode(manager.getHistory().last().metadata)
            assertEquals("plan complete", telemetry?.reasoning)
        }

    @Test
    fun `telemetry excludes raw provider reasoning`() {
        val telemetry =
            ResponseTelemetryMetadata.decode(
                ResponseTelemetryMetadata.encode(
                    ProviderTurnResponse("test", "answer", reasoning = "raw provider thinking"),
                    includeReasoning = true,
                ),
            )

        assertNull(telemetry?.reasoning)
    }

    @Test
    fun `stream message clears telemetry after a repetition retry`() =
        runBlocking {
            val db =
                de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
                    .create("jdbc:h2:mem:test")
            val provider = mockk<LLMProvider>(relaxed = true)
            every { provider.streamReactive(any<ChatRequestContext>()) } returns
                Flux.just(
                    ChatResponse(
                        model = "test",
                        message = Message("assistant", "repeated response ".repeat(30)),
                        done = true,
                        providerTurn = ProviderTurnResponse("test", "", finishReason = ProviderFinishReason.STOP),
                    ),
                )
            every { provider.chatReactive(any<ChatRequestContext>()) } returns
                Mono.just(ChatResponse(model = "test", message = Message("assistant", "replacement"), done = true))
            val manager = AgentManager(db, provider, AgentToolConfigService(db), ToolEventBus(), TodoEventBus(), AppConfigBean(db))

            assertEquals(
                "replacement",
                manager.streamMessage(
                    "hi",
                    onChunk = {},
                    userEntryId = "11111111-1111-4111-8111-111111111111",
                    assistantEntryId = "22222222-2222-4222-8222-222222222222",
                ),
            )
            assertNull(ResponseTelemetryMetadata.decode(manager.getHistory().last().metadata))
        }
}
