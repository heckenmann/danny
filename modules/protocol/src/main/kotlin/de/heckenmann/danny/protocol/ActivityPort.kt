/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.model.ToolLiveState
import kotlinx.serialization.Serializable

/** Application activity events translated for the presentation layer. */
interface ActivityPort {
    /** Registers a listener for tool activity changes. */
    fun addToolListener(listener: (ToolActivity) -> Unit): AutoCloseable

    /** Registers a listener for sub-agent lifecycle changes. */
    fun addAgentListener(listener: (AgentActivity) -> Unit): AutoCloseable

    /** Registers a listener for server-owned workspace download status changes. */
    fun addDownloadListener(listener: (DownloadActivity) -> Unit): AutoCloseable = AutoCloseable {}

    /** Requests cancellation of one active execution belonging to the supplied request. */
    fun cancelToolExecution(
        executionId: String,
        requestId: String?,
    ): Boolean = false

    /** Fetches current invocation state once after subscribing, not on resize or every progress frame. */
    fun activeToolActivities(): List<ToolActivity> = emptyList()
}

/** One tool execution transition. */
@Serializable
data class ToolActivity(
    /** Stable identifier of the tool being executed. */
    val toolId: String,
    /** Request that owns this execution, or null when no request was associated. */
    val requestId: String? = null,
    /** Lifecycle transition represented by this event. */
    val phase: ToolActivityPhase,
    /** Success flag for the execution outcome, meaningful when it finishes. */
    val success: Boolean = true,
    /** Tool-call identifier assigned by the model provider, when available. */
    val providerToolCallId: String? = null,
    /** Assistant turn that owns the tool presentation row, when known. */
    val parentAssistantTurnId: String? = null,
    /** Ordering value used to place the tool call within its presentation context. */
    val sequence: Int? = null,
    /** Identifier shared by the members of a tool batch, when applicable. */
    val batchId: String? = null,
    /** Position of this call in its batch, when applicable. */
    val batchSequence: Int? = null,
    /** Latest structured live snapshot, or null if no snapshot was attached. */
    val liveState: ToolLiveState? = null,
    /** Server execution identifier used for tracking or cancellation, when available. */
    val executionId: String? = null,
    /** Workspace area that may need refreshing after the tool changes it. */
    val changedArea: String? = null,
)

/** Tool execution phase. */
@Serializable
enum class ToolActivityPhase {
    STARTED,
    UPDATED,
    FINISHED,
}

/** One sub-agent lifecycle transition. */
@Serializable
data class AgentActivity(
    /** Identifier of the sub-agent producing the activity. */
    val agentId: String,
    /** Whether the sub-agent started or finished. */
    val phase: AgentActivityPhase,
)

/** Sub-agent lifecycle phase. */
@Serializable
enum class AgentActivityPhase {
    STARTED,
    FINISHED,
}

/** A server-owned workspace download status transition. */
@Serializable
data class DownloadActivity(
    /** Identifier that correlates progress updates for the same download. */
    val id: String,
    /** Destination path relative to the managed workspace. */
    val relativePath: String,
    /** Current lifecycle state reported by the downloader. */
    val status: DownloadActivityStatus,
    /** Number of bytes transferred so far. */
    val downloadedBytes: Long,
    /** Expected download length in bytes, or null if the server did not supply it. */
    val totalBytes: Long? = null,
    /** Additional status or failure detail, when available. */
    val detail: String? = null,
    /** Reported media type of the downloaded content, when available. */
    val mimeType: String? = null,
    /** Size of the resulting workspace artifact in bytes, when known. */
    val sizeBytes: Long? = null,
    /** SHA-256 digest recorded for the downloaded artifact, when available. */
    val sha256: String? = null,
    /** Artifact validation outcome, or null when no outcome was reported. */
    val validationResult: String? = null,
)

/** Lifecycle statuses reported for a workspace download. */
@Serializable
enum class DownloadActivityStatus {
    STARTED,
    PAUSED,
    RESUMED,
    COMPLETED,
    CANCELLED,
    FAILED,
}
