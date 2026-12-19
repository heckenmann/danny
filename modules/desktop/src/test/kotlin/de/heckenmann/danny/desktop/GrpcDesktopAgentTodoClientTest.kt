/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import de.heckenmann.danny.protocol.Agent
import de.heckenmann.danny.protocol.AgentExecutionSnapshot
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.AgentStatus
import de.heckenmann.danny.protocol.TodoItem
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.protocol.TodoProgress
import de.heckenmann.danny.server.DannyGrpcServer
import de.heckenmann.danny.server.DannyGrpcSessionService
import de.heckenmann.danny.server.GrpcDesktopAgentService
import de.heckenmann.danny.server.GrpcDesktopTodoService
import io.grpc.StatusRuntimeException
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks agent/todo operations and todo updates through the live desktop transport. */
class GrpcDesktopAgentTodoClientTest {
    @Test
    fun `execution controls and todo progress stay on the local channel`() =
        runBlocking {
            val agent = Agent("agent", "Test agent", "test", AgentStatus.IDLE)
            val state = AgentExecutionSnapshot(true, setOf(agent.id))
            val agents = mockk<AgentPort>()
            val todo = TodoItem("todo", "Fixture", createdAt = Instant.parse("2026-01-01T01:02:03.123456789Z"))
            val progress = TodoProgress(todo.id, "delta", agentId = agent.id)
            val todos = mockk<TodoPort>()
            val publish = CompletableFuture<(TodoProgress) -> Unit>()
            val received = CompletableFuture<TodoProgress>()
            val unsubscribed = CompletableFuture<Unit>()
            every { agents.list() } returns listOf(agent)
            coEvery { agents.pause(agent.id) } returns state
            every { todos.add(todo.description) } returns todo
            every { todos.addProgressListener(any()) } answers {
                publish.complete(firstArg())
                AutoCloseable { unsubscribed.complete(Unit) }
            }

            DannyGrpcServer(
                sessionService = DannyGrpcSessionService(mockk()),
                inProcessName = UUID.randomUUID().toString(),
                desktopServices =
                    listOf(
                        GrpcDesktopAgentService(agents),
                        GrpcDesktopTodoService(todos),
                    ),
            ).use { server ->
                server.start()
                val ui =
                    LocalApplicationConnection(server.inProcessServerName()).use {
                        it.awaitReady()
                        val application = it.application
                        assertEquals(listOf(agent), application.agents.list())
                        assertEquals(state, application.agents.pause(agent.id))
                        assertEquals(todo, application.todos.add(todo.description))
                        application.todos.addProgressListener { value -> received.complete(value) }.use {
                            publish.get(3, TimeUnit.SECONDS)(progress)
                            assertEquals(progress, received.get(3, TimeUnit.SECONDS))
                        }
                        unsubscribed.get(3, TimeUnit.SECONDS)
                        application
                    }
                assertFailsWith<StatusRuntimeException> { ui.todos.add(todo.description) }
                assertFailsWith<StatusRuntimeException> { ui.agents.list() }
                verify(exactly = 1) { todos.add(todo.description) }
            }
        }
}
