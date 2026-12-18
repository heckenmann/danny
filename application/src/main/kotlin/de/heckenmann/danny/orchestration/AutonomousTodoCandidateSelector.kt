/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.orchestration

import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.agent.SubAgentExecutionControl
import de.heckenmann.danny.knowledge.TodoStore
import de.heckenmann.danny.todo.Todo

/** Selects executable todos while respecting decomposition and agent eligibility. */
internal class AutonomousTodoCandidateSelector(
    private val todoStore: TodoStore,
    private val subAgents: Map<String, SubAgent>,
    private val taskPlanner: AutonomousTaskPlanner,
    private val decompositionScheduler: AutonomousTodoDecompositionScheduler,
    private val executionControl: SubAgentExecutionControl?,
) {
    /** Finds the next pending todo that can be claimed by an eligible idle agent. */
    fun find(requestedTodoId: String? = null): TodoExecutionCandidate? =
        findNextAssignableTodo(
            todoStore
                .listTodos()
                .filterNot {
                    decompositionScheduler.isDecomposing(it.id) || shouldDecomposeBeforeExecution(it, requestedTodoId)
                },
            subAgents,
            requestedTodoId = requestedTodoId,
            isCompatible = taskPlanner::compatible,
            isAgentEligible = { agentId -> executionControl?.isExecutionAllowed(agentId) ?: true },
        )

    /** Returns requested todos in their persisted display order. */
    fun orderRequested(todoIds: List<String>): List<String> {
        val positions = todoStore.listTodos().associate { it.id to it.position }
        return todoIds.sortedBy { positions[it] ?: Int.MAX_VALUE }
    }

    private fun shouldDecomposeBeforeExecution(
        todo: Todo,
        requestedTodoId: String?,
    ): Boolean =
        requestedTodoId == null &&
            todo.decompositionDepth == 0 &&
            taskPlanner.shouldDecompose(todo) &&
            !decompositionScheduler.hasAttemptedDecomposition(todo.id)
}
