/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.status

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.AgentActivityPhase
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.protocol.TodoState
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

/**
 * Connects transport-owned agent and todo events to the in-flight indicator.
 *
 * The coordinator emits `STATUS:BUSY` and `STATUS:IDLE` notifications while
 * autonomous work progresses. This effect translates those notifications into
 * [InFlightStateHolder] updates so the header indicator and the conversation
 * inline indicators show active sub-agents and todos.
 *
 * @param inFlight Mutable in-flight state holder owned by the Compose app
 * @param activityPort Transport-owned agent lifecycle events
 * @param todoPort Transport-owned todo events
 */
@Composable
internal fun RegisterAgentStatusCallback(
    inFlight: InFlightStateHolder,
    activityPort: ActivityPort,
    todoPort: TodoPort,
) {
    DisposableEffect(inFlight, activityPort) {
        val handle =
            activityPort.addAgentListener { event ->
                when (event.phase) {
                    AgentActivityPhase.STARTED -> inFlight.markAgentStart(event.agentId)
                    AgentActivityPhase.FINISHED -> inFlight.markAgentEnd(event.agentId)
                }
            }
        onDispose { handle.close() }
    }
    DisposableEffect(inFlight, todoPort) {
        val handle =
            todoPort.addListener { change ->
                val todo = change.todo ?: return@addListener
                val currentTodo = inFlight.state.value.currentTodoInProgress
                val currentTodoId = currentTodo?.id
                if (todo.status == TodoState.IN_PROGRESS) {
                    inFlight.setCurrentTodoInProgress(todo)
                } else if (currentTodoId == todo.id) {
                    inFlight.setCurrentTodoInProgress(null)
                }
            }
        onDispose { handle.close() }
    }
}
