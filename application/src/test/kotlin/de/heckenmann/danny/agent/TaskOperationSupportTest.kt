/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.tools.DannyTool
import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.agent.tools.ToolRegistry
import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.success
import de.heckenmann.danny.knowledge.SubAgentConfigStore
import de.heckenmann.danny.task.TaskOperation
import io.mockk.every
import io.mockk.mockk
import org.springframework.beans.factory.ObjectProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TaskOperationSupportTest {
    @Test
    fun `schema enumerations restrict known actions while missing declarations remain unknown`() {
        fun tool(
            id: String,
            schema: String,
            functionName: String = id,
        ) = object : DannyTool {
            override val definition = ToolDefinition(ToolId(id), functionName, "Test", schema)

            override fun execute(
                inputJson: String,
                context: Map<String, Any>,
            ) = success(id, "OK")
        }
        val registry =
            ToolRegistry(
                listOf(
                    tool("known", """{"properties":{"action":{"enum":["read"]}}}"""),
                    tool("unknown", "{}"),
                    tool("javascript:execute", "{}", "javascript_execute"),
                ),
                ToolEventBus(),
            )
        val reference = mockk<ObjectProvider<ToolRegistry>>()
        every { reference.ifAvailable } returns registry
        val service = AgentToolConfigService(mockk<SubAgentConfigStore>(relaxed = true), registry = reference)
        val agent = SubAgent("worker", "Worker", "Role")
        assertTrue(service.supportsOperation(agent, TaskOperation("known", "read")))
        assertFalse(service.supportsOperation(agent, TaskOperation("known", "write")))
        assertTrue(service.supportsOperation(agent, TaskOperation("unknown", "read")))
        assertFalse(service.supportsOperation(agent, TaskOperation("missing", "read")))
        assertFalse(service.supportsOperation(agent, TaskOperation("javascript:execute")))
        assertEquals("missing_tool", service.providerToolName("missing:tool"))
        assertEquals("x".repeat(80), service.providerToolName("x".repeat(80)))
    }
}
