/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.task.TaskContract
import kotlinx.serialization.Serializable

/** Explicit desktop RPC arguments for DesktopTodoContractRequest. */
@Serializable
data class DesktopTodoContractRequest(
    /** User-facing description of the task to create. */
    val description: String,
    /** Structured requirements applied before a worker can claim the new task. */
    val contract: TaskContract,
    /** Agent to assign at creation, when specified. */
    val assignedAgentId: String?,
)

/** Explicit desktop RPC arguments for DesktopTodoDescriptionRequest. */
@Serializable
data class DesktopTodoDescriptionRequest(
    /** Identifier of the task whose description is being edited. */
    val todoId: String,
    /** Replacement description shown in the task list. */
    val description: String,
)

/** Explicit desktop RPC arguments for DesktopTodoStatusRequest. */
@Serializable
data class DesktopTodoStatusRequest(
    /** Identifier of the task whose lifecycle state is changing. */
    val todoId: String,
    /** Requested lifecycle state for the task. */
    val status: TodoState,
)

/** Explicit desktop RPC arguments for DesktopTodoAssignmentRequest. */
@Serializable
data class DesktopTodoAssignmentRequest(
    /** Identifier of the task whose assignment is changing. */
    val todoId: String,
    /** Replacement agent, or null to remove the assignment. */
    val agentId: String?,
)
