/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Agent lifecycle, configuration, and execution operations exposed to the UI. */
interface AgentPort {
    /** Lists all persisted sub-agents. */
    fun list(): List<Agent>

    /** Creates and persists a sub-agent from a named template. */
    fun create(
        name: String,
        role: String,
        templateName: String,
    ): Agent

    /** Updates one agent and returns the updated value, or null when absent. */
    fun update(
        id: String,
        name: String,
        role: String,
        config: AgentConfig,
    ): Agent?

    /** Deletes one agent. */
    fun delete(id: String): Boolean

    /** Returns the number of active jobs for one agent. */
    fun activeJobCount(agentId: String): Int

    /** Reads the global and individual execution gates. */
    fun executionSnapshot(): AgentExecutionSnapshot

    /** Pauses all sub-agent execution. */
    suspend fun pauseAll(): AgentExecutionSnapshot

    /** Resumes all sub-agent execution. */
    suspend fun resumeAll(): AgentExecutionSnapshot

    /** Pauses one sub-agent. */
    suspend fun pause(agentId: String): AgentExecutionSnapshot

    /** Resumes one sub-agent. */
    suspend fun resume(agentId: String): AgentExecutionSnapshot

    /** Returns the tools available for one agent configuration. */
    fun toolsFor(agentId: String): Set<String>

    /** Returns tool definitions that can be selected in the editor. */
    fun toolDefinitions(): List<ToolDefinition>

    /** Returns the current Main Agent selections and runtime restrictions. */
    fun mainAgentTools(): List<MainAgentToolSetting> = emptyList()

    /** Applies a user selection without modifying sub-agent grants. */
    fun setMainAgentTool(
        id: String,
        selected: Boolean,
    ): Unit = error("Danny's tool settings are unavailable.")

    /** Approves the selected main-only certificate tool through the user-owned Settings surface. */
    fun approveMainCertificateTool(id: String): Unit = error("Certificate tool approval is unavailable.")

    /** Registers a listener for execution state changes. */
    fun addExecutionListener(listener: (AgentExecutionSnapshot) -> Unit): AutoCloseable

    /** Registers a listener for agent persistence changes. */
    fun addChangeListener(listener: () -> Unit): AutoCloseable
}

/** Persisted sub-agent DTO independent of application implementation types. */
@Serializable
data class Agent(
    /** Persistent identifier for configuration and execution requests. */
    val id: String,
    /** Display name shown in the agent list. */
    val name: String,
    /** Configured role that describes the agent's responsibilities. */
    val role: String,
    /** Current runtime availability of the agent. */
    val status: AgentStatus,
    /** Description of the work currently assigned, if any. */
    val currentTask: String? = null,
    /** Persistent to-do associated with the current run, if any. */
    val currentTodoId: String? = null,
    /** Recorded conversation messages associated with this agent. */
    val chatHistory: List<ConversationMessage> = emptyList(),
    /** Execution and model settings stored for the agent. */
    val config: AgentConfig = AgentConfig(),
)

/** Runtime state of one sub-agent. */
enum class AgentStatus {
    IDLE,
    BUSY,
    OFFLINE,
}

/** Runtime and model configuration for a sub-agent. */
@Serializable
data class AgentConfig(
    /** Configured timeout for running the agent. */
    val timeout: Int = 60,
    /** Maximum number of retries allowed by the agent configuration. */
    val maxRetries: Int = 3,
    /** Configured memory limit in megabytes. */
    val memoryLimitMb: Long = 512,
    /** Provider selected for this agent, when overridden. */
    val provider: String? = null,
    /** Model selected for the agent, when overridden. */
    val model: String? = null,
    /** Optional sampling temperature passed to the model. */
    val temperature: Double? = null,
    /** Optional nucleus sampling threshold passed to the model. */
    val topP: Double? = null,
    /** Optional model token limit. */
    val maxTokens: Int? = null,
    /** Optional variant of the selected model. */
    val variant: String? = null,
    /** Additional option values associated with the model configuration. */
    val options: Map<String, String> = emptyMap(),
    /** Explicit tool selection when one is stored. */
    val tools: List<String>? = null,
    /** Name of the template used to seed these settings, if recorded. */
    val templateName: String? = null,
    /** Capability names enabled for this agent. */
    val enabledCapabilities: Set<String> = setOf("CHAT"),
    /** Model selections keyed by capability name. */
    val capabilityModels: Map<String, String> = emptyMap(),
) {
    /** Provides the role templates used by agent creation and transport clients. */
    companion object {
        /** Configurations offered by the agent creation dialog. */
        val templates: Map<String, AgentConfig> =
            mapOf(
                "researcher" to AgentConfig(timeout = 120, maxRetries = 5, memoryLimitMb = 512),
                "coder" to AgentConfig(timeout = 180, maxRetries = 3, memoryLimitMb = 1024),
                "documenter" to AgentConfig(timeout = 90, maxRetries = 2, memoryLimitMb = 256),
                "reviewer" to AgentConfig(timeout = 150, maxRetries = 3, memoryLimitMb = 768),
                "tester" to AgentConfig(timeout = 120, maxRetries = 4, memoryLimitMb = 512),
            )

        /** Creates a configuration from a named template. */
        fun fromTemplate(name: String): AgentConfig = (templates[name] ?: AgentConfig()).copy(templateName = name)
    }
}

/** Global and per-agent execution gate state. */
@Serializable
data class AgentExecutionSnapshot(
    /** Whether execution is paused for all sub-agents. */
    val globallyPaused: Boolean,
    /** Identifiers of agents with individual pause gates set. */
    val pausedAgentIds: Set<String> = emptySet(),
)

/** Tool metadata displayed in the sub-agent editor. */
@Serializable
data class ToolDefinition(
    /** Identifier used to select the tool in configuration. */
    val id: String,
    /** User-facing summary of what the tool does. */
    val description: String,
)

/** The user's choice is distinct from whether the tool can execute in this runtime. */
@Serializable
data class MainAgentToolSetting(
    /** Tool metadata for rendering this settings entry. */
    val definition: ToolDefinition,
    /** Whether the user selected the tool, independently of runtime restrictions. */
    val selected: Boolean,
    /** Reason the selected tool cannot currently run, when applicable. */
    val restriction: String? = null,
    /** Whether settings may offer the explicit certificate-access approval action. */
    val canApproveCertificateAccess: Boolean = false,
)
