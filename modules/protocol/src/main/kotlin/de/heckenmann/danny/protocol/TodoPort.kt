/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.task.TaskAttemptResult
import de.heckenmann.danny.task.TaskContract
import kotlinx.serialization.Serializable
import java.time.Instant

/** Lifecycle state of a persisted todo item at the presentation boundary. */
enum class TodoState {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
}

/** Immutable todo record exchanged between a desktop client and the application server. */
@Serializable
data class TodoItem(
    /** Persistent identifier used for task updates and output lookups. */
    val id: String,
    /** User-facing description of the work to do. */
    val description: String,
    /** Current lifecycle state of the task. */
    val status: TodoState = TodoState.PENDING,
    /** Position in the persisted task ordering. */
    val position: Int = 0,
    /** Agent currently assigned, if any. */
    val assignedAgentId: String? = null,
    /** Creation time when recorded. */
    @Serializable(with = DesktopInstantSerializer::class)
    val createdAt: Instant? = null,
    /** Most recent update time when recorded. */
    @Serializable(with = DesktopInstantSerializer::class)
    val updatedAt: Instant? = null,
    /** Sequence used to position the item in the conversation timeline. */
    val timelineSequence: Long = 0,
    /** Completion time when recorded. */
    @Serializable(with = DesktopInstantSerializer::class)
    val completedAt: Instant? = null,
    /** Optional deadline for the task. */
    @Serializable(with = DesktopInstantSerializer::class)
    val dueDate: Instant? = null,
    /** Structured execution requirements when the task has a contract. */
    val contract: TaskContract? = null,
    /** Explanation of an unmet execution requirement when one is reported. */
    val executionGap: String? = null,
)

/** Minimal agent identity needed by todo assignment controls. */
@Serializable
data class AgentSummary(
    /** Stable agent identifier used when assigning a task. */
    val id: String,
    /** Display name shown in the assignment controls. */
    val name: String,
)

/** Todo mutation delivered to a presentation client. */
@Serializable
data class TodoChange(
    /** Updated task snapshot when the mutation includes one. */
    val todo: TodoItem? = null,
    /** Identifier of the affected task when supplied separately. */
    val todoId: String? = null,
    /** Whether the mutation removed the task. */
    val removed: Boolean = false,
    /** Whether the mutation changed the task order. */
    val reordered: Boolean = false,
)

/**
 * Incremental assistant output produced while a todo is processing.
 *
 * @property reviewing Worker output has ended and main-agent approval is pending
 */
@Serializable
data class TodoProgress(
    /** Identifier of the task producing this progress event. */
    val todoId: String,
    /** Incremental assistant text carried by this event. */
    val delta: String = "",
    /** Whether this stream has signalled completion. */
    val completed: Boolean = false,
    /** Execution identifier used to separate successive runs of the task. */
    val executionId: String? = null,
    /** Agent that produced the output when identified. */
    val agentId: String? = null,
    val reviewing: Boolean = false,
)

/** Persisted assistant output associated with a completed todo execution. */
@Serializable
data class TodoResponseSnapshot(
    /** Task identifier used to associate this output with its list item. */
    val todoId: String,
    /** Persisted assistant response text. */
    val text: String,
    /** Agent associated with the response, if recorded. */
    val agentId: String? = null,
    /** Recorded attempt outcomes linked to the execution. */
    val attempts: List<TaskAttemptResult> = emptyList(),
)

/** Combined todo edit submitted as one atomic mutation. */
@Serializable
data class TodoUpdate(
    /** Persistent identifier of the task being updated. */
    val todoId: String,
    /** Replacement description for the task. */
    val description: String,
    /** Lifecycle state to apply in the same mutation. */
    val status: TodoState,
    /** Replacement agent assignment, or null to clear it. */
    val assignedAgentId: String?,
    /** Contract supplied when replacing the stored execution requirements. */
    val contract: TaskContract? = null,
    /** Whether the mutation replaces the stored contract rather than preserving it. */
    val replaceContract: Boolean = false,
)

/** Transport-neutral todo operations used by the todo panel. */
interface TodoPort {
    /** Reads the current persisted todo list. */
    fun list(): List<TodoItem>

    /** Reads deleted todo snapshots retained for conversation reconstruction. */
    fun deletedSnapshots(limit: Int = 100): List<TodoItem> = emptyList()

    /** Reads persisted todo output for the supplied todo identifiers. */
    fun responseSnapshots(todoIds: Set<String>): List<TodoResponseSnapshot> = emptyList()

    /** Reads agents available for assignment. */
    fun agents(): List<AgentSummary>

    /** Creates a pending todo. */
    fun add(description: String): TodoItem

    /** Creates an optional contract and assignment atomically, before autonomous workers can claim it. */
    fun addContract(
        description: String,
        contract: TaskContract,
        assignedAgentId: String?,
    ): TodoItem = throw UnsupportedOperationException("Contract creation is unavailable")

    /** Updates a todo description. */
    fun updateDescription(
        todoId: String,
        description: String,
    ): Boolean

    /** Applies description, status, and assignment in one atomic mutation. */
    fun update(update: TodoUpdate): Boolean

    /** Updates a todo lifecycle state. */
    fun updateStatus(
        todoId: String,
        status: TodoState,
    ): Boolean

    /** Updates the assigned agent, or clears it when null. */
    fun updateAssignedAgent(
        todoId: String,
        agentId: String?,
    ): Boolean

    /** Starts one todo when it is startable. */
    fun start(todoId: String): Boolean

    /** Stops one todo without changing completed items. */
    fun stop(todoId: String): Boolean

    /** Starts all startable todos. */
    fun startAll()

    /** Stops all active todos while preserving completed items. */
    fun stopAll()

    /** Reorders todos by their identifiers. */
    fun reorder(orderedIds: List<String>): Boolean

    /** Removes one todo. */
    fun remove(todoId: String): Boolean

    /** Observes persisted todo mutations. */
    fun addListener(listener: (TodoChange) -> Unit): AutoCloseable

    /** Observes transient streaming output for an active todo. */
    fun addProgressListener(listener: (TodoProgress) -> Unit): AutoCloseable
}
