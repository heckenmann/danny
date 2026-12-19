/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.task

import kotlinx.serialization.Serializable

/** Immutable execution and acceptance contract shared by server, tools and presentation. */
@Serializable
data class TaskContract(
    /** Serialized schema version, independent of edits to the contract. */
    val version: Int = 1,
    /** Revision number of this execution contract. */
    val revision: Long = 1,
    /** Outcome the worker is asked to produce. */
    val objective: String,
    /** Inputs explicitly selected for the worker and any source checks. */
    val inputs: List<TaskInput> = emptyList(),
    /** Workspace artifacts the worker is expected to produce. */
    val deliverables: List<TaskDeliverable> = emptyList(),
    /** Checks used by the server and reviewer to decide acceptance. */
    val criteria: List<TaskCriterion> = emptyList(),
    /** Limits the worker needs to respect while pursuing the objective. */
    val constraints: List<String> = emptyList(),
    /** Conditions that tell the worker when to stop instead of continuing. */
    val stopConditions: List<String> = emptyList(),
    /** Tool operations that must be available to execute this contract. */
    val requiredOperations: List<TaskOperation> = emptyList(),
    /** Restrictions on tool access, workspace resources and shared history. */
    val policy: TaskPolicy = TaskPolicy(),
    /** Reviewer agent to request after execution, or null if not assigned. */
    val reviewerAgentId: String? = null,
    /** Parent to-do for a decomposed contract, or null for a standalone task. */
    val parentTodoId: String? = null,
    /** Parent acceptance criteria delegated to this child. */
    val parentCriterionIds: List<String> = emptyList(),
)

/** Explicitly selected input; source documents never become system instructions. */
@Serializable
data class TaskInput(
    /** Identifier used by criteria and worker citations to refer to this input. */
    val id: String,
    /** Workspace path for a file input, or null if the input is not a workspace file. */
    val path: String? = null,
    /** External source URL, or null if this input does not reference one. */
    val sourceUrl: String? = null,
    /** Referenced to-do, or null if this input is not taken from another task. */
    val todoId: String? = null,
)

/** Artifact that a worker is expected to produce in the managed workspace. */
@Serializable
data class TaskDeliverable(
    /** Identifier used by acceptance criteria and worker artifact references. */
    val id: String,
    /** What the artifact should contain or provide. */
    val description: String,
    /** Expected destination within the managed workspace. */
    val path: String,
)

/** Server-supported check for one criterion; MANUAL remains unchecked until independent inspection. */
@Serializable
enum class TaskCheckMethod {
    FILE_EXISTS,
    TEXT_CONTAINS,
    JSON_VALID,
    SOURCE_QUOTE,
    MANUAL,
}

/** Measurable requirement; expected text is data, not an executable expression. */
@Serializable
data class TaskCriterion(
    /** Identifier used when recording evidence for this criterion. */
    val id: String,
    /** Outcome or evidence that satisfies this requirement. */
    val description: String,
    /** Deliverable to inspect, or null for a criterion not tied to a deliverable. */
    val artifactId: String? = null,
    /** Server check to run, or manual inspection when no automated check applies. */
    val method: TaskCheckMethod = TaskCheckMethod.MANUAL,
    /** Literal expected value for applicable checks, or null if not specified. */
    val expected: String? = null,
    /** Selected input to inspect for a source check, or null when not applicable. */
    val sourceInputId: String? = null,
    /** Whether acceptance requires this check to be satisfied. */
    val required: Boolean = true,
    /** Tool designated to perform the check, or null when no tool is specified. */
    val executionTool: String? = null,
)

/** Explicit capability requirement, using stable internal tool identities. */
@Serializable
data class TaskOperation(
    /** Stable internal identifier of the required tool. */
    val tool: String,
    /** Required operation on that tool, or null when access to the tool alone suffices. */
    val action: String? = null,
)

/** Optional narrowing; null means inherit, while an empty collection denies every member. */
@Serializable
data class TaskPolicy(
    /** Allowed tool identifiers, or null to inherit the parent restriction. */
    val tools: List<String>? = null,
    /** Per-tool action allowlists applied in addition to the tool restriction. */
    val actions: Map<String, List<String>> = emptyMap(),
    /** Allowed workspace resources, or null to inherit the parent scope. */
    val resources: List<String>? = null,
    /** Whether the worker is allowed to see the agent history. */
    val includeAgentHistory: Boolean = false,
)
