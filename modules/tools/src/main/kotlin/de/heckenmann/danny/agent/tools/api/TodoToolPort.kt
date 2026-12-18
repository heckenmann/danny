/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Todo and result operations needed by the todos tool. */
interface TodoToolPort {
    /** Lists todos. */
    fun list(): List<ToolTodo>

    /** Checks whether an assigned agent exists. */
    fun agentExists(agentId: String): Boolean

    /** Adds a todo and returns its identifier. */
    fun add(
        description: String,
        assignedAgentId: String,
    ): String

    /** Atomically creates a todo or returns the existing normalized-description match. */
    fun addIfAbsent(
        description: String,
        assignedAgentId: String,
    ): ToolTodoCreation

    /** Creates a contracted task atomically; legacy adapters cannot silently discard it. */
    fun addIfAbsent(
        description: String,
        assignedAgentId: String,
        contract: de.heckenmann.danny.task.TaskContract?,
    ): ToolTodoCreation {
        require(contract == null) { "Task contracts are unsupported by this adapter" }
        return addIfAbsent(description, assignedAgentId)
    }

    /** Reads bounded attempt details; the accepted record is distinct from failed attempts. */
    fun attempts(
        id: String,
        offset: Int = 0,
        limit: Int = 10,
    ): List<de.heckenmann.danny.task.TaskAttemptResult> = emptyList()

    /** Applies supplied todo fields as one mutation. */
    fun update(request: TodoUpdateRequest): Boolean

    /** Applies a todo status transition. */
    fun setStatus(
        id: String,
        status: String,
    ): Boolean

    /** Starts one pending or cancelled todo. */
    fun start(id: String): Boolean

    /** Starts all pending and cancelled todos. */
    fun startAll(): Int

    /** Stops one pending or in-progress todo. */
    fun stop(id: String): Boolean

    /** Stops all pending and in-progress todos. */
    fun stopAll(): Int

    /** Removes a todo. */
    fun remove(id: String): Boolean

    /** Reorders a todo. */
    fun moveToPosition(
        id: String,
        position: Int,
    ): Boolean

    /** Loads the stored todo result. */
    fun result(id: String): String?
}

/** Todo projection used by the tools module. */
data class ToolTodo(
    /** Persistent identifier used for further task operations. */
    val id: String,
    /** Description of the work associated with this task. */
    val description: String,
    /** Current lifecycle state reported by the task store. */
    val status: String,
    /** Position of the item in the task list. */
    val position: Int,
    /** Identifier of the assigned agent, if any. */
    val assignedAgentId: String?,
    /** Structured execution requirements when a contract exists. */
    val contract: de.heckenmann.danny.task.TaskContract? = null,
    /** Reported reason execution requirements have not been met, if any. */
    val executionGap: String? = null,
)

/** Result of an atomic todo creation attempt. */
data class ToolTodoCreation(
    /** New task or the existing normalized-description match. */
    val todo: ToolTodo,
    /** Whether this request inserted a new task rather than reusing one. */
    val created: Boolean,
)

/** Controls whether an update keeps, clears, or sets an assignment. */
enum class TodoAssignmentMode {
    UNCHANGED,
    CLEAR,
    SET,
}

/** Transport-neutral todo update request with explicit assignment semantics. */
data class TodoUpdateRequest(
    /** Persistent identifier of the task to update. */
    val id: String,
    /** Replacement description when supplied. */
    val description: String? = null,
    /** Whether to preserve, clear, or replace the current assignment. */
    val assignmentMode: TodoAssignmentMode = TodoAssignmentMode.UNCHANGED,
    /** Agent to assign when the assignment mode requests a replacement. */
    val assignedAgentId: String? = null,
    /** Replacement lifecycle state when supplied. */
    val status: String? = null,
    /** Contract to store when the update replaces execution requirements. */
    val contract: de.heckenmann.danny.task.TaskContract? = null,
    /** Whether the update replaces the existing contract instead of preserving it. */
    val replaceContract: Boolean = false,
)
