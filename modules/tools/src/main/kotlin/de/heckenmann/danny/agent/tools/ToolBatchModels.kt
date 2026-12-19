/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Resource limits for one independent, non-atomic batch. */
data class ToolBatchLimits(
    /** Maximum number of child calls in one batch. */
    val maxItems: Int = 32,
    /** Maximum number of children that may execute concurrently. */
    val maxConcurrency: Int = 4,
    /** Character budget for arguments submitted with the batch. */
    val maxArgumentCharacters: Int = 262144,
    /** Character budget for returned child results. */
    val maxResultCharacters: Int = 65536,
    /** Execution time limit for the batch in milliseconds. */
    val timeoutMillis: Long = 60000,
)

/** One caller identity and canonical tool invocation. */
data class ToolBatchItem(
    /** Caller-supplied identifier used to correlate this item with its outcome. */
    val id: String,
    /** Canonical registered name of the tool to invoke. */
    val tool: String,
    /** Structured argument object passed to the child tool. */
    val arguments: JsonObject,
)

/** Immutable request metadata and limits shared by every child. */
data class ToolBatchRequest(
    /** Child invocations in declaration order. */
    val items: List<ToolBatchItem>,
    /** Tool identifiers permitted in this request. */
    val enabledTools: Set<String>,
    /** Request-scoped context shared by the child invocations. */
    val context: Map<String, Any> = emptyMap(),
    /** Resource bounds applied to this batch. */
    val limits: ToolBatchLimits = ToolBatchLimits(),
    /** Correlation identifier for this batch execution. */
    val batchId: String =
        java.util.UUID
            .randomUUID()
            .toString(),
)

/** Terminal child state; a batch never rolls back successful siblings. */
@Serializable
enum class ToolBatchStatus { SUCCESS, FAILURE, SKIPPED, CANCELLED }

/** Bounded per-item result, returned in declaration order. */
@Serializable
data class ToolBatchOutcome(
    /** Original item identifier used to match the outcome to the request. */
    val id: String,
    /** Name of the tool targeted by this item. */
    val name: String,
    /** Terminal execution status of this child. */
    val status: ToolBatchStatus,
    /** Structured child result or classified failure details. */
    val result: de.heckenmann.danny.agent.tools.api.ToolResultEnvelope,
    /** Measured elapsed time for the child in milliseconds. */
    val durationMillis: Long = 0,
) {
    /** Indicates whether the canonical child result succeeded. */
    val success: Boolean get() = result.success

    /** Provides a compact diagnostic for immediate JavaScript argument-error rejection. */
    val error: String? get() = result.error?.message

    /** Identifies argument errors that must abort a batch immediately. */
    val errorCode: de.heckenmann.danny.agent.tools.api.ToolErrorCode? get() = result.error?.code
}

/** Rejects an entire batch before any child starts. */
class ToolBatchValidationException(
    val category: String,
    message: String,
) : IllegalArgumentException(message)
