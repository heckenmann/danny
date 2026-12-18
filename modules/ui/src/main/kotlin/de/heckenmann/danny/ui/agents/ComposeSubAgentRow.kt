/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.agents

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.Agent
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun SubAgentRow(
    agent: Agent,
    activeJobCount: Int,
    individuallyPaused: Boolean,
    globallyPaused: Boolean,
    agentPort: AgentPort,
    providerPort: ProviderPort,
    modalRequester: ComposeModalRequester,
    onStatusChanged: (String) -> Unit,
    refresh: () -> Unit,
    scope: CoroutineScope,
    onExecutionStateChanged: () -> Unit,
) {
    PanelContentCard(modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
        EntryWithActions(
            actionCount = 4,
            body = {
                Text(
                    agent.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(agent.status.name.labelizeEnumName())
                        if (globallyPaused) append(" · globally paused")
                        if (individuallyPaused) append(" · individually paused")
                        append(" · active jobs $activeJobCount")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(agent.role, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            actions = {
                ActionIconButton(
                    icon = if (individuallyPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    description = if (individuallyPaused) "Resume Expert" else "Pause Expert",
                    onClick = {
                        scope.launch {
                            if (individuallyPaused) {
                                agentPort.resume(agent.id)
                                onStatusChanged("Resumed ${agent.name}")
                            } else {
                                agentPort.pause(agent.id)
                                onStatusChanged("Paused ${agent.name}")
                            }
                            onExecutionStateChanged()
                        }
                    },
                )
                ActionIconButton(
                    icon = Icons.Filled.History,
                    description = "View Expert logs",
                    onClick = {
                        modalRequester.requestInfo(
                            ComposeInfoModal(
                                title = "${agent.name} logs",
                                message = subAgentLogSummary(agent, activeJobCount),
                            ),
                        )
                    },
                )
                ActionIconButton(
                    icon = Icons.Filled.Edit,
                    description = "Configure Expert details",
                    onClick = {
                        modalRequester.request(
                            ComposeContentModal(title = "Configure ${agent.name}") { dismiss ->
                                SubAgentDetailsEditor(
                                    agent = agent,
                                    agentPort = agentPort,
                                    providerPort = providerPort,
                                    onSaved = {
                                        refresh()
                                        onStatusChanged("Saved ${it.name}")
                                        dismiss()
                                    },
                                )
                            },
                        )
                    },
                )
                ActionIconButton(
                    icon = Icons.Filled.Delete,
                    description = "Delete Expert",
                    onClick = {
                        modalRequester.requestConfirmation(
                            ComposeConfirmationModal(
                                title = "Delete Expert?",
                                message = "Delete '${agent.name}' and its persisted configuration.",
                                confirmDescription = "Delete Expert",
                            ) {
                                agentPort.delete(agent.id)
                                refresh()
                            },
                        )
                    },
                )
            },
        )
    }
}

internal fun subAgentLogSummary(
    agent: Agent,
    activeJobCount: Int,
): String =
    buildString {
        appendLine("Status: ${agent.status}")
        appendLine("Active jobs: $activeJobCount")
        appendLine("Current task: ${agent.currentTask.orEmpty().ifBlank { "None" }}")
        appendLine("Current todo: ${agent.currentTodoId.orEmpty().ifBlank { "None" }}")
        appendLine()
        appendLine("Recent chat history")
        val recentMessages = agent.chatHistory.takeLast(12)
        if (recentMessages.isEmpty()) {
            appendLine("No recent chat history.")
        } else {
            recentMessages.forEachIndexed { index, message ->
                appendLine("${index + 1}. ${message.role.uppercase()}")
                appendLine(
                    message.content
                        .trim()
                        .ifBlank { "(empty)" }
                        .take(1200),
                )
                appendLine()
            }
        }
    }.trimEnd()
