/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.AgentToolPort
import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolAgentExecutionStatus
import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField
import de.heckenmann.danny.agent.tools.api.ToolResult

/**
 * Pauses, resumes, or inspects sub-agent execution gates.
 *
 * The main agent can control the global gate with `{\"action\":\"pause\"}` or
 * target one worker with `{\"action\":\"pause\",\"agentId\":\"...\"}`.
 */
@AgentTool
class SubAgentsExecutionTool(
    private val agents: AgentToolPort,
) : DannyTool {
    override val definition =
        ToolDefinition(
            id = ToolId("subagents:execution"),
            name = ToolId("subagents:execution").toFunctionName(),
            description =
                "Inspect or change Expert execution. Input: " +
                    "{\"action\":\"status|pause|resume\",\"agentId\":\"optional-agent-id\"}. " +
                    "Without agentId, pause/resume controls all Experts. " +
                    "Danny remains active and individual pauses survive global resume.",
            input = subAgentsExecutionToolInput,
        )

    override fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): ToolResult {
        val input = parseObject(inputJson)
        val action = input.string("action")?.ifBlank { null } ?: subAgentsExecutionToolInput.default("action")
        val agentId = input.string("agentId")
        return runCatching { agents.control(action, agentId) }
            .fold(
                onSuccess = { success("subagents:execution", formatStatus(it)) },
                onFailure = { failure("subagents:execution", it.message ?: "Execution control failed") },
            )
    }

    private fun formatStatus(status: ToolAgentExecutionStatus): String =
        buildString {
            appendLine("Global state: ${status.globalState}")
            status.agentId?.let { appendLine("Agent $it state: ${status.agentState}") }
            appendLine("Effective state: ${status.effectiveState}")
            appendLine("Pause reason: ${status.pauseReason}")
            append("Individually paused agents: ${status.pausedAgentIds.ifEmpty { listOf("none") }.joinToString(", ")}")
        }
}

private val subAgentsExecutionToolInput = AnnotatedToolInput(SubAgentsExecutionToolInput::class.java)

@ToolInputContract(
    additionalProperties = ToolInputAdditionalProperties.ALLOW,
)
private class SubAgentsExecutionToolInput(
    @ToolInputField(choices = ["status", "pause", "resume"], defaultValue = "status")
    val action: String?,
    @ToolInputField(description = "Omit for the global gate. Supply an existing Expert ID to target it.")
    val agentId: String?,
)
