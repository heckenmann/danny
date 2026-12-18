/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.todo

import de.heckenmann.danny.task.TaskAttemptResult
import de.heckenmann.danny.task.TaskContract
import java.time.Instant

/**
 * Lifecycle state for a persisted todo item.
 */
enum class TodoStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
}

/** Explains why a todo reached a terminal state. */
enum class TodoTerminalReason {
    COMPLETED,
    USER_CANCELLED,
    REVIEW_REJECTED,
    REVIEW_FAILED,
    RETRIES_EXHAUSTED,
    EXECUTION_FAILED,
    AGENT_REMOVED,
    REASSIGNED,
    INTERRUPTED,
    DECOMPOSED,
}

/**
 * Work item that can be tracked by the user and assigned to sub-agents.
 *
 * @property id Stable todo identifier
 * @property description User-facing task description
 * @property status Current lifecycle state
 * @property position Sort key defining the todo list order; lower values appear earlier
 * @property assignedAgentId Sub-agent currently responsible for the item; optional for legacy rows, required for new todos created by tools
 * @property createdAt Creation timestamp
 * @property updatedAt Last mutation timestamp used for activity ordering
 * @property timelineSequence Database-backed total ordering key for the latest activity
 * @property completedAt Completion timestamp, set only after completion
 * @property dueDate Optional deadline supplied by the user or planner
 * @property terminalDetail Safe explanation of a terminal failure, when applicable
 * @property decompositionDepth Persisted decomposition generation; generated children execute as leaves
 */
data class Todo(
    val id: String,
    var description: String,
    var status: TodoStatus = TodoStatus.PENDING,
    var position: Int = 0,
    var assignedAgentId: String? = null,
    val createdAt: Instant = Instant.now(),
    var updatedAt: Instant = createdAt,
    var timelineSequence: Long = 0,
    var completedAt: Instant? = null,
    val dueDate: Instant? = null,
    var terminalDetail: String? = null,
    val decompositionDepth: Int = 0,
    /** Structured requirements for verifying the task result, when configured. */
    val contract: TaskContract? = null,
    /** Verified attempt result accepted as the to-do outcome. */
    val acceptedResult: TaskAttemptResult? = null,
)

/** Assignment mutation requested together with a todo update. */
internal sealed interface TodoAssignmentChange {
    /** Keep the current assignment unchanged. */
    data object Unchanged : TodoAssignmentChange

    /** Remove the current assignment. */
    data object Clear : TodoAssignmentChange

    /** Assign the todo to the supplied agent. */
    data class Set(
        /** Identifier of the Expert to assign. */
        val agentId: String,
    ) : TodoAssignmentChange
}

/** Complete todo mutation applied and persisted as one database operation. */
internal data class TodoUpdateCommand(
    /** Identifier of the to-do being changed. */
    val id: String,
    /** Replacement description, or null to leave it unchanged. */
    val description: String? = null,
    /** Requested assignment change, independent of status changes. */
    val assignment: TodoAssignmentChange = TodoAssignmentChange.Unchanged,
    /** Requested status transition, or null to retain the current status. */
    val status: TodoStatus? = null,
    /** Detail associated with the requested terminal transition. */
    val terminalDetail: String? = null,
    /** Replacement contract, or null to clear it when replacement is requested. */
    val contract: TaskContract? = null,
    /** Whether this command replaces or clears the current contract. */
    val replaceContract: Boolean = false,
)
