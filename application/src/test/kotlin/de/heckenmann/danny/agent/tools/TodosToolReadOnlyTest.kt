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
class TodosToolReadOnlyTest {
    @Test
    fun `sub-agent can read todos but cannot change lifecycle`() {
        val tempDb =
            createTempDirectory("danny-todos-tool-read-only-worker")
                .resolve("todos-tool.db")
                .toString()
        val db = KnowledgeDbTestFactory.create(tempDb)
        try {
            val manager = mockk<AgentManager>()
            every { manager.getSubAgent(any()) } returns SubAgent(id = "agent-1", name = "Coder", role = "Implementation")
            every { manager.todoManager } returns TodoManager(db, TodoEventBus())
            val tool = todosToolWithoutScheduling(db, manager)
            val added =
                tool.execute(
                    jsonReadOnly(
                        "action" to "add",
                        "description" to "Protected task",
                        "assignedAgentId" to "agent-1",
                    ),
                )
            val id = added.content.removePrefix("Added todo ")
            val workerContext = mapOf<String, Any>("agentId" to "agent-1")

            assertFalse(tool.execute(jsonReadOnly("action" to "complete", "id" to id), workerContext).success)
            assertFalse(
                tool
                    .execute(
                        jsonReadOnly("action" to "update", "id" to id, "status" to "COMPLETED"),
                        workerContext,
                    ).success,
            )
            assertTrue(tool.execute(jsonReadOnly("action" to "list"), workerContext).success)
            assertEquals(TodoStatus.PENDING, db.listTodos().single().status)
        } finally {
            db.close()
        }
    }
}

private fun jsonReadOnly(vararg pairs: Pair<String, Any>): String =
    pairs.joinToString(", ", prefix = "{ ", postfix = " }") { (key, value) ->
        val encoded = if (value is String) "\"$value\"" else value.toString()
        "\"$key\": $encoded"
    }
