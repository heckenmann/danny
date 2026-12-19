/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.agent.startAllTodos
import de.heckenmann.danny.agent.startTodo
import de.heckenmann.danny.agent.stopAllTodos
import de.heckenmann.danny.agent.stopTodo
import de.heckenmann.danny.protocol.AgentSummary
import de.heckenmann.danny.protocol.TodoChange
import de.heckenmann.danny.protocol.TodoItem
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.protocol.TodoProgress
import de.heckenmann.danny.protocol.TodoResponseSnapshot
import de.heckenmann.danny.protocol.TodoState
import de.heckenmann.danny.protocol.TodoUpdate
import de.heckenmann.danny.todo.Todo
import de.heckenmann.danny.todo.TodoEventBus
import de.heckenmann.danny.todo.TodoStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.springframework.stereotype.Component

/** Spring adapter that keeps todo persistence and agent execution behind [TodoPort]. */
@Component
class SpringTodoPort(
    private val agentManager: AgentManager,
    private val todoEventBus: TodoEventBus,
) : TodoPort {
    override fun list(): List<TodoItem> =
        agentManager.getTodosFromDb().map {
            it.toTodoItem().copy(executionGap = if (it.contract == null) null else agentManager.autonomousCoordinator.executionGap(it))
        }

    override fun deletedSnapshots(limit: Int): List<TodoItem> = agentManager.todoManager.getDeletedTodos(limit).map(Todo::toTodoItem)

    override fun responseSnapshots(todoIds: Set<String>): List<TodoResponseSnapshot> =
        todoIds.mapNotNull { todoId ->
            val memory = agentManager.memoryStore.searchMemories("todo:$todoId", limit = 1).firstOrNull()
            val attempts =
                agentManager.taskExecutionService
                    ?.attempts(todoId, 0, 10, agentManager.todoManager.getById(todoId)?.acceptedResult)
                    .orEmpty()
            if (memory == null && attempts.isEmpty()) {
                null
            } else {
                TodoResponseSnapshot(
                    todoId = todoId,
                    text = memory?.todoResponseText().orEmpty(),
                    attempts = attempts,
                )
            }
        }

    override fun agents(): List<AgentSummary> = agentManager.getSubAgents().map(SubAgent::toAgentSummary)

    override fun add(description: String): TodoItem = agentManager.todoManager.add(description).toTodoItem()

    override fun addContract(
        description: String,
        contract: de.heckenmann.danny.task.TaskContract,
        assignedAgentId: String?,
    ): TodoItem =
        agentManager.todoManager
            .addIfAbsent(description, assignedAgentId, contract)
            .todo
            .toTodoItem()

    override fun updateDescription(
        todoId: String,
        description: String,
    ): Boolean = agentManager.todoManager.update(todoId, description)

    override fun update(update: TodoUpdate): Boolean =
        agentManager.todoManager.update(
            de.heckenmann.danny.todo.TodoUpdateCommand(
                id = update.todoId,
                description = update.description,
                assignment =
                    update.assignedAgentId?.let(de.heckenmann.danny.todo.TodoAssignmentChange::Set)
                        ?: de.heckenmann.danny.todo.TodoAssignmentChange.Clear,
                status = update.status.toTodoStatus(),
                contract = update.contract,
                replaceContract = update.replaceContract,
            ),
        )

    override fun updateStatus(
        todoId: String,
        status: TodoState,
    ): Boolean = agentManager.todoManager.updateStatus(todoId, status.toTodoStatus())

    override fun updateAssignedAgent(
        todoId: String,
        agentId: String?,
    ): Boolean = agentManager.todoManager.updateAssignedAgent(todoId, agentId)

    override fun start(todoId: String): Boolean = agentManager.startTodo(todoId)

    override fun stop(todoId: String): Boolean = agentManager.stopTodo(todoId)

    override fun startAll() {
        agentManager.startAllTodos()
    }

    override fun stopAll() {
        agentManager.stopAllTodos()
    }

    override fun reorder(orderedIds: List<String>): Boolean = agentManager.todoManager.reorder(orderedIds)

    override fun remove(todoId: String): Boolean = agentManager.todoManager.remove(todoId)

    override fun addListener(listener: (TodoChange) -> Unit): AutoCloseable =
        todoEventBus.addListener { change ->
            listener(
                TodoChange(
                    todo = change.todo?.toTodoItem(),
                    todoId = change.todoId,
                    removed = change.type == de.heckenmann.danny.todo.TodoChangeType.REMOVED,
                    reordered = change.type == de.heckenmann.danny.todo.TodoChangeType.REORDERED,
                ),
            )
        }

    override fun addProgressListener(listener: (TodoProgress) -> Unit): AutoCloseable =
        todoEventBus.addProgressListener { update ->
            listener(
                TodoProgress(
                    todoId = update.todoId,
                    delta = update.delta,
                    completed = update.completed,
                    executionId = update.executionId,
                    agentId = update.agentId,
                    reviewing = update.reviewing,
                ),
            )
        }
}

private fun Todo.toTodoItem(): TodoItem =
    TodoItem(
        id = id,
        description = description,
        status = status.toTodoState(),
        position = position,
        assignedAgentId = assignedAgentId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        timelineSequence = timelineSequence,
        completedAt = completedAt,
        dueDate = dueDate,
        contract = contract,
    )

private fun SubAgent.toAgentSummary(): AgentSummary = AgentSummary(id = id, name = name)

private fun TodoStatus.toTodoState(): TodoState =
    when (this) {
        TodoStatus.PENDING -> TodoState.PENDING
        TodoStatus.IN_PROGRESS -> TodoState.IN_PROGRESS
        TodoStatus.COMPLETED -> TodoState.COMPLETED
        TodoStatus.CANCELLED -> TodoState.CANCELLED
    }

private fun TodoState.toTodoStatus(): TodoStatus =
    when (this) {
        TodoState.PENDING -> TodoStatus.PENDING
        TodoState.IN_PROGRESS -> TodoStatus.IN_PROGRESS
        TodoState.COMPLETED -> TodoStatus.COMPLETED
        TodoState.CANCELLED -> TodoStatus.CANCELLED
    }

private fun de.heckenmann.danny.knowledge.Memory.todoResponseText(): String =
    runCatching {
        Json
            .parseToJsonElement(content)
            .jsonObject["summary"]
            ?.jsonPrimitive
            ?.content
    }.getOrNull()?.takeIf(String::isNotBlank) ?: content
