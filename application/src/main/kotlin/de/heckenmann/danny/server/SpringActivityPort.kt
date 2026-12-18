/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.AgentStatusCallbackAdapter
import de.heckenmann.danny.agent.tools.ToolCallPhase
import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.agent.tools.ToolRegistry
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.AgentActivity
import de.heckenmann.danny.protocol.AgentActivityPhase
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.ToolActivity
import de.heckenmann.danny.protocol.ToolActivityPhase
import de.heckenmann.danny.workspace.WorkspaceDownloadEventBus
import org.springframework.stereotype.Component

/** Translates application event buses into protocol-owned activity events. */
@Component
class SpringActivityPort(
    private val toolEventBus: ToolEventBus,
    private val agentStatusCallbackAdapter: AgentStatusCallbackAdapter,
    private val workspaceDownloadEventBus: WorkspaceDownloadEventBus = WorkspaceDownloadEventBus(),
    private val toolRegistry: ToolRegistry,
) : ActivityPort {
    override fun cancelToolExecution(
        executionId: String,
        requestId: String?,
    ): Boolean = toolRegistry.cancelLiveExecution(executionId, requestId)

    override fun activeToolActivities(): List<ToolActivity> = toolRegistry.liveExecutionSnapshots().map(::toolActivity)

    override fun addToolListener(listener: (ToolActivity) -> Unit): AutoCloseable =
        toolEventBus.addListener { event ->
            listener(toolActivity(event))
        }

    private fun toolActivity(event: de.heckenmann.danny.agent.tools.ToolCallEvent): ToolActivity =
        ToolActivity(
            toolId = event.toolId,
            requestId = event.requestId ?: event.context["requestId"]?.toString(),
            phase =
                when (event.phase) {
                    ToolCallPhase.STARTED -> ToolActivityPhase.STARTED
                    ToolCallPhase.UPDATED -> ToolActivityPhase.UPDATED
                    ToolCallPhase.FINISHED -> ToolActivityPhase.FINISHED
                },
            success = event.result.success,
            providerToolCallId = event.providerToolCallId,
            parentAssistantTurnId = event.parentAssistantTurnId,
            sequence = event.sequence,
            batchId = event.context["batchId"] as? String,
            batchSequence = event.context["batchSequence"] as? Int,
            liveState = event.liveState,
            executionId = event.executionId,
            changedArea = event.changedArea(),
        )

    override fun addAgentListener(listener: (AgentActivity) -> Unit): AutoCloseable =
        agentStatusCallbackAdapter.addListener { agentId, message ->
            when {
                message.startsWith("STATUS:BUSY") -> listener(AgentActivity(agentId, AgentActivityPhase.STARTED))
                message.startsWith("STATUS:IDLE") -> listener(AgentActivity(agentId, AgentActivityPhase.FINISHED))
            }
        }

    override fun addDownloadListener(listener: (DownloadActivity) -> Unit): AutoCloseable = workspaceDownloadEventBus.addListener(listener)
}
