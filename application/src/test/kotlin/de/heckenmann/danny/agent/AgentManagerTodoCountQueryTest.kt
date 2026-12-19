/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent
import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.todo.TodoEventBus
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertTrue

@de.heckenmann.danny.testsupport.DatabaseTest
class AgentManagerTodoCountQueryTest {
    @Test
    fun `sendMessage uses model path for todo count question`() =
        runBlocking {
            val db =
                de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
                    .create("jdbc:h2:mem:test")
            val provider = mockk<LLMProvider>(relaxed = true)
            coEvery { provider.isConnected() } returns true
            every { provider.chatReactive(any<ChatRequestContext>()) } returns
                Mono.just(
                    ChatResponse(
                        model = "test",
                        message = Message("assistant", "model-count-response"),
                        done = true,
                    ),
                )
            val manager = AgentManager(db, provider, AgentToolConfigService(db), ToolEventBus(), TodoEventBus(), AppConfigBean(db))

            manager.todoManager.add("Task A")
            manager.todoManager.add("Task B")
            manager.todoManager.add("Task C")

            val response = manager.sendMessage("Wie viele todos gibt es aktuell?")

            assertTrue(response.contains("model-count-response"), "Expected model response, got: $response")
            verify(exactly = 1) { provider.chatReactive(any<ChatRequestContext>()) }
        }

    @Test
    fun `sendMessage does not hijack explicit todo list request`() =
        runBlocking {
            val db =
                de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
                    .create("jdbc:h2:mem:test")
            val provider = mockk<LLMProvider>(relaxed = true)
            coEvery { provider.isConnected() } returns true
            every { provider.chatReactive(any<ChatRequestContext>()) } returns
                Mono.just(
                    ChatResponse(
                        model = "test",
                        message = Message("assistant", "list-response"),
                        done = true,
                    ),
                )
            val manager = AgentManager(db, provider, AgentToolConfigService(db), ToolEventBus(), TodoEventBus(), AppConfigBean(db))

            manager.todoManager.add("Task A")
            val response = manager.sendMessage("show all todos")

            assertTrue(response.contains("list-response"), "Expected LLM path for list intent, got: $response")
            verify(exactly = 1) { provider.chatReactive(any<ChatRequestContext>()) }
        }
}
