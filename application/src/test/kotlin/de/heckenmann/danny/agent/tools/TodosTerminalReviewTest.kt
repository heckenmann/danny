/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.todo.TodoEventBus
import de.heckenmann.danny.todo.TodoManager
import de.heckenmann.danny.todo.TodoStatus
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@de.heckenmann.danny.testsupport.DatabaseTest
class TodosTerminalReviewTest {
    @Test
    fun `automatic terminal review cannot mutate or recreate a terminal todo`() {
        val tempDb = createTempDirectory("danny-todos-tool-terminal-review").resolve("todos-tool.db").toString()
        val db = KnowledgeDbTestFactory.create(tempDb)
        try {
            val manager = mockk<AgentManager>()
            every { manager.getSubAgent(any()) } returns SubAgent(id = "agent-1", name = "Coder", role = "Implementation")
            every { manager.todoManager } returns TodoManager(db, TodoEventBus())
            val tool = todosToolWithoutScheduling(db, manager)
            val added =
                tool.execute(
                    json(
                        "action" to "add",
                        "description" to "Run script",
                        "assignedAgentId" to "agent-1",
                    ),
                )
            val id = added.content.removePrefix("Added todo ")
            db.saveTodo(db.listTodos().single().copy(status = TodoStatus.COMPLETED))
            val reviewContext = mapOf(AUTOMATIC_TERMINAL_REVIEW_CONTEXT_KEY to true)
            val update =
                tool.execute(
                    json("action" to "update", "id" to id, "description" to "Run script again", "status" to "PENDING"),
                    reviewContext,
                )
            val add =
                tool.execute(
                    json(
                        "action" to "add",
                        "description" to "Run script again",
                        "assignedAgentId" to "agent-1",
                    ),
                    reviewContext,
                )

            assertFalse(update.success)
            assertTrue(update.error!!.contains("cannot mutate todos"))
            assertFalse(add.success)
            assertTrue(add.error!!.contains("cannot mutate todos"))

            val lifecycleAttempts =
                listOf(
                    json("action" to "complete", "id" to id),
                    json("action" to "cancel", "id" to id),
                    json("action" to "start", "id" to id),
                    json("action" to "start-all"),
                    json("action" to "stop", "id" to id),
                    json("action" to "stop-all"),
                    json("action" to "remove", "id" to id),
                    json("action" to "reorder", "id" to id, "position" to 0),
                ).map { input -> tool.execute(input, reviewContext) }

            assertTrue(lifecycleAttempts.all { !it.success })
            assertTrue(lifecycleAttempts.all { it.error!!.contains("cannot mutate todos") })
            assertEquals(TodoStatus.COMPLETED, db.listTodos().single().status)
        } finally {
            db.close()
        }
    }
}

private fun json(vararg pairs: Pair<String, Any>): String =
    "{ " +
        pairs.joinToString(", ") { (key, value) ->
            val encoded = if (value is String) "\"$value\"" else value.toString()
            "\"$key\": $encoded"
        } +
        " }"
