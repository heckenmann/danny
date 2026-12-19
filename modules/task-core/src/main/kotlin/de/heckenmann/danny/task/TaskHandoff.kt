/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.task

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Worker-reported outcome, distinct from server verification and final acceptance. */
@Serializable
enum class TaskOutcome { PRODUCED, PARTIAL, BLOCKED }

/** Check outcome; absent or unsupported execution is NOT_CHECKED, never a pass. */
@Serializable
enum class TaskCheckState { PASSED, FAILED, NOT_CHECKED }

/** Independent review proposal, separate from the final guarded acceptance decision. */
@Serializable
enum class TaskReviewState { APPROVED, RETRY, FAILED }

/** Worker artifact reference; version is asserted only after server observation. */
@Serializable
data class TaskArtifact(
    /** Contract deliverable identifier claimed by the worker. */
    val id: String,
    /** Workspace path claimed by the worker for that deliverable. */
    val path: String,
)

/** Explicit source attribution supporting a material claim. */
@Serializable
data class TaskSource(
    /** Selected contract input cited as evidence. */
    val inputId: String,
    /** Claim that this input is cited to support. */
    val claim: String,
)

/** Worker report only; it cannot forge trusted identifiers or verified check outcomes. */
@Serializable
data class WorkerHandoff(
    /** Concise worker account of what was done. */
    val summary: String,
    /** Worker-reported result, not a verification or acceptance decision. */
    val outcome: TaskOutcome,
    /** Artifacts the worker reports producing at contract paths. */
    val artifacts: List<TaskArtifact> = emptyList(),
    /** Sources the worker cites for material claims. */
    val sources: List<TaskSource> = emptyList(),
    /** Unresolved conditions the worker says prevented completion. */
    val blockers: List<String> = emptyList(),
    /** Suggested continuation, or null when the worker does not propose one. */
    val nextAction: String? = null,
) {
    /** Strict decoding prevents worker JSON from setting server-owned provenance. */
    companion object {
        /** Provider-neutral schema for the worker-only report; trusted provenance is absent. */
        fun schema(): String =
            """{"type":"object","properties":{"summary":{"type":"string"},"outcome":{"type":"string","enum":["PRODUCED","PARTIAL","BLOCKED"]},"artifacts":{"type":"array","items":{"type":"object","properties":{"id":{"type":"string"},"path":{"type":"string"}},"required":["id","path"],"additionalProperties":false}},"sources":{"type":"array","items":{"type":"object","properties":{"inputId":{"type":"string"},"claim":{"type":"string"}},"required":["inputId","claim"],"additionalProperties":false}},"blockers":{"type":"array","items":{"type":"string"}},"nextAction":{"type":["string","null"]}},"required":["summary","outcome","artifacts","sources","blockers","nextAction"],"additionalProperties":false}"""

        /** Validates worker references against the immutable contract. */
        fun parse(
            text: String,
            contract: TaskContract,
        ): WorkerHandoff {
            require(text.length <= TaskContractCodec.MAX_CHARACTERS) { "Worker handoff exceeds the size limit" }
            val result = Json.decodeFromString<WorkerHandoff>(text)
            require(result.summary.isNotBlank() && result.summary.length <= 8_192) { "Worker summary must be bounded and non-blank" }
            require(
                result.artifacts.size <= 32 &&
                    result.artifacts
                        .map {
                            it.id
                        }.distinct()
                        .size == result.artifacts.size,
            ) { "Invalid artifact references" }
            result.artifacts.forEach { artifact ->
                require(
                    contract.deliverables.any { it.id == artifact.id && it.path == artifact.path },
                ) { "Artifact does not match the task contract" }
            }
            require(
                result.sources.size <= 32 &&
                    result.sources.all { source ->
                        contract.inputs.any { it.id == source.inputId } && source.claim.length <= 2_000
                    },
            ) { "Invalid source references" }
            require(result.blockers.size <= 32 && result.blockers.all { it.length <= 2_000 }) { "Invalid blockers" }
            require(result.nextAction == null || result.nextAction.length <= 2_000) { "Next action exceeds the limit" }
            return result
        }
    }
}

/** Server-observed artifact identity; a digest establishes version, not correctness. */
@Serializable
data class ObservedArtifact(
    /** Contract deliverable identifier associated with this observation. */
    val id: String,
    /** Workspace path checked by the server. */
    val path: String,
    /** SHA-256 digest of the observed bytes, or null when unavailable. */
    val sha256: String? = null,
    /** Detected media type, or null when it was not determined. */
    val mimeType: String? = null,
    /** Length of the observed file in bytes, or null when unavailable. */
    val sizeBytes: Long? = null,
    /** Result of inspecting the artifact for this attempt. */
    val state: TaskCheckState,
    /** Server explanation of what was found at the workspace path. */
    val detail: String,
    /** Latest recheck result, or null when no separate current state is recorded. */
    val currentState: TaskCheckState? = null,
)

/** Server-owned criterion evidence independent of worker claims. */
@Serializable
data class TaskObservation(
    /** Contract criterion this observation evaluates. */
    val criterionId: String,
    /** Server's measured pass, fail or not-checked result. */
    val state: TaskCheckState,
    /** Server explanation of the observation or why the check was not run. */
    val detail: String,
)

/** Durable, idempotent attempt record with trusted provenance and explicit acceptance. */
@Serializable
data class TaskAttemptResult(
    /** To-do whose work this attempt records. */
    val todoId: String,
    /** Agent responsible for executing the attempt. */
    val agentId: String,
    /** Execution identifier used to correlate evidence and deduplicate persistence. */
    val executionId: String,
    /** Attempt number within the to-do's execution history. */
    val attempt: Int,
    /** Revision of the contract used for this attempt. */
    val contractRevision: Long,
    /** Version of the prompt that guided the worker. */
    val promptVersion: String,
    /** Worker's unverified handoff, kept separate from server evidence. */
    val reported: WorkerHandoff,
    /** Artifacts the server observed while checking the handoff. */
    val artifacts: List<ObservedArtifact>,
    /** Server-generated results for individual acceptance criteria. */
    val observations: List<TaskObservation>,
    /** Redacted evidence of terminal tool outcomes available for review. */
    val toolEvidence: List<TaskToolObservation> = emptyList(),
    /** Independent reviewer feedback, or null when none has been recorded. */
    val reviewFeedback: String? = null,
    /** Independent verdict, or null when no verdict has been recorded. */
    val reviewVerdict: TaskReviewState? = null,
    /** Whether this attempt was accepted at the time of its decision. */
    val accepted: Boolean = false,
    /** Whether this attempt is currently selected as the accepted result. */
    val currentAccepted: Boolean = false,
    /** Serialized schema version for persisted attempt records. */
    val version: Int = 1,
    /** Exact contract used by the attempt, or null for records without a snapshot. */
    val contractSnapshot: TaskContract? = null,
    /** Recorded versions of selected inputs by input ID, with null for an unavailable version. */
    val inputVersions: Map<String, String?> = emptyMap(),
) {
    /** Bounded JSON for detail retrieval and persistence. */
    fun encode(): String =
        resultJson.encodeToString(this).also { require(it.length <= 262_144) { "Attempt record exceeds the size limit" } }

    /** Encodes attempt details with defaults so persisted records retain their full shape. */
    companion object {
        private val resultJson = Json { encodeDefaults = true }
    }
}

/** Terminal tool observation without persisting raw secret-bearing output. */
@Serializable
data class TaskToolObservation(
    /** Tool identifier associated with this result. */
    val tool: String,
    /** Whether the observed tool operation succeeded. */
    val success: Boolean,
    /** Whether the tool operation was dispatched asynchronously. */
    val asynchronous: Boolean,
)
