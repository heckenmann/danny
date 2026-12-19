/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import java.time.Instant

/** Sub-agent lifecycle and inspection operations needed by agent tools. */
interface AgentToolPort {
    /** Lists sub-agents. */
    fun list(): List<ToolAgent>

    /** Reads scheduler counts. */
    fun queue(): ToolAgentQueue

    /** Finds a sub-agent. */
    fun get(id: String): ToolAgent?

    /** Creates a sub-agent. */
    fun create(
        name: String,
        role: String,
        templateName: String,
    ): ToolAgent

    /** Updates a sub-agent. */
    fun update(
        id: String,
        name: String?,
        role: String?,
        config: ToolAgentConfig,
    ): Boolean

    /** Validates a proposed capability/model assignment without mutating the agent. */
    fun validate(config: ToolAgentConfig) = Unit

    /** Deletes a sub-agent. */
    fun delete(id: String): Boolean

    /** Resolves enabled tool identifiers. */
    fun tools(id: String): List<String>

    /** Resolves registered tools the agent's current model and policy make eligible for delegation. */
    fun discoverableTools(id: String): List<String>

    /** Resolves the matching configuration identifier. */
    fun configId(id: String): String?

    /** Reads a configuration description. */
    fun configDescription(configId: String): String

    /** Reads recent work-log entries. */
    fun logs(
        id: String,
        limit: Int,
    ): List<ToolAgentLog>

    /** Creates a configuration from a template. */
    fun template(templateName: String): ToolAgentConfig

    /** Returns or changes the global/per-agent execution gates. */
    fun control(
        action: String,
        agentId: String?,
    ): ToolAgentExecutionStatus
}

/** Tool-owned sub-agent projection. */
data class ToolAgent(
    /** Identifier used to look up this sub-agent. */
    val id: String,
    /** Display name shown in sub-agent listings. */
    val name: String,
    /** Assigned role that describes the sub-agent’s responsibilities. */
    val role: String,
    /** Reported lifecycle status of the sub-agent. */
    val status: String,
    /** Description of the work in progress, if any. */
    val currentTask: String?,
    /** Identifier of the to-do currently assigned to the sub-agent, if any. */
    val currentTodoId: String?,
    /** Configuration exposed to sub-agent tools. */
    val config: ToolAgentConfig,
)

/** Tool-owned agent configuration. */
data class ToolAgentConfig(
    /** Configured execution time limit. */
    val timeout: Int = 60,
    /** Maximum number of retry attempts. */
    val maxRetries: Int = 3,
    /** Configured memory limit in megabytes. */
    val memoryLimitMb: Long = 512,
    /** Provider selected for this agent, if explicitly configured. */
    val provider: String? = null,
    /** Model selected for this agent, if explicitly configured. */
    val model: String? = null,
    /** Sampling temperature override, if set. */
    val temperature: Double? = null,
    /** Nucleus sampling threshold override, if set. */
    val topP: Double? = null,
    /** Maximum token count override, if set. */
    val maxTokens: Int? = null,
    /** Optional variant of the selected model. */
    val variant: String? = null,
    /** Additional model or provider options keyed by option name. */
    val options: Map<String, String> = emptyMap(),
    /** Explicit tool identifiers, or null when no list was specified. */
    val tools: List<String>? = null,
    /** Name of the template used for this configuration, if available. */
    val templateName: String? = null,
    /** Capabilities enabled for this sub-agent. */
    val enabledCapabilities: Set<String> = setOf("CHAT"),
    /** Model selections keyed by capability. */
    val capabilityModels: Map<String, String> = emptyMap(),
)

/** Current sub-agent scheduler counts. */
data class ToolAgentQueue(
    /** Number of sub-agent executions currently active. */
    val active: Int,
    /** Number of sub-agent executions waiting to start. */
    val queued: Int,
)

/** Tool-facing projection of the shared sub-agent execution gates. */
data class ToolAgentExecutionStatus(
    /** Identifier of the agent queried or changed, if the action targets one. */
    val agentId: String?,
    /** Execution gate state shared by all sub-agents. */
    val globalState: String,
    /** Individual gate state when an agent is targeted. */
    val agentState: String?,
    /** Execution state after applying the global and individual gates. */
    val effectiveState: String,
    /** Explanation of the reported pause state. */
    val pauseReason: String,
    /** Identifiers of sub-agents with an individual pause in effect. */
    val pausedAgentIds: List<String>,
)

/** One persisted sub-agent work-log entry. */
data class ToolAgentLog(
    /** Time the entry was recorded. */
    val createdAt: Instant,
    /** Text recorded in the sub-agent’s work log. */
    val content: String,
)
