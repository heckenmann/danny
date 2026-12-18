/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.components.ScrollableColumn
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.status.PanelStatus
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import kotlinx.coroutines.launch

/**
 * Sub-agent management panel for creating, configuring, and deleting
 * worker agents.
 *
 * Use cases: UC-0000015, UC-0000016, UC-0000018, UC-0000051,
 * UC-0000071.
 *
 * @param agentPort Source of sub-agent lifecycle and job execution
 * @param providerPort Provider catalog for inherited provider/model
 * @param modalRequester Modal requester used for destructive confirmations
 */
@Composable
internal fun SubAgentsPanel(
    agentPort: AgentPort,
    providerPort: ProviderPort,
    modalRequester: ComposeModalRequester,
    activityPort: ActivityPort,
    todoPort: TodoPort,
) {
    var agents by remember { mutableStateOf(agentPort.list()) }
    var executionSnapshot by remember { mutableStateOf(agentPort.executionSnapshot()) }
    var status by remember { mutableStateOf("Ready") }
    val scope = rememberCoroutineScope()
    val refresh = {
        agents = agentPort.list()
        executionSnapshot = agentPort.executionSnapshot()
    }
    DisposableEffect(agentPort) {
        val handle =
            agentPort.addExecutionListener { snapshot ->
                scope.launch { executionSnapshot = snapshot }
            }
        onDispose { handle.close() }
    }
    DisposableEffect(todoPort) {
        val handle = todoPort.addListener { scope.launch { refresh() } }
        onDispose { handle.close() }
    }
    ToolEventRefreshEffect(
        activityPort = activityPort,
        toolIds = setOf("agent:create", "agent:update", "agent:delete", "agent:list", "subagents:execution"),
        onRefresh = refresh,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize().padding(8.dp)) {
        PanelActionRow {
            ActionIconButton(
                icon = if (executionSnapshot.globallyPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                description =
                    if (executionSnapshot.globallyPaused) {
                        "Resume all Experts"
                    } else {
                        "Pause all Experts"
                    },
                onClick = {
                    scope.launch {
                        if (executionSnapshot.globallyPaused) {
                            agentPort.resumeAll()
                        } else {
                            agentPort.pauseAll()
                        }
                        executionSnapshot = agentPort.executionSnapshot()
                    }
                },
            )
            ActionIconButton(
                icon = Icons.Filled.Add,
                description = "Create Expert",
                onClick = {
                    modalRequester.request(
                        ComposeContentModal(title = "Create Expert") { dismiss ->
                            SubAgentCreationForm(
                                agentPort = agentPort,
                                onCreated = {
                                    refresh()
                                    status = "Created Expert"
                                    dismiss()
                                },
                                onCancel = dismiss,
                            )
                        },
                    )
                },
            )
        }
        Text(
            if (executionSnapshot.globallyPaused) {
                "All Experts paused"
            } else {
                "Experts running"
            },
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        )
        ScrollableColumn("Experts scrollbar", Modifier.weight(1f)) {
            if (agents.isEmpty()) {
                PanelEmptyState(
                    title = "No Experts",
                    body = "Create a named role to delegate focused work from the main session.",
                )
            } else {
                agents.forEach { agent ->
                    SubAgentRow(
                        agent = agent,
                        activeJobCount = agentPort.activeJobCount(agent.id),
                        individuallyPaused = agent.id in executionSnapshot.pausedAgentIds,
                        globallyPaused = executionSnapshot.globallyPaused,
                        agentPort = agentPort,
                        providerPort = providerPort,
                        modalRequester = modalRequester,
                        onStatusChanged = { status = it },
                        refresh = refresh,
                        scope = scope,
                        onExecutionStateChanged = { executionSnapshot = agentPort.executionSnapshot() },
                    )
                }
            }
        }
        PanelStatus(status)
    }
}
