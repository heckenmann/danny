/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import kotlinx.serialization.Serializable

/** Snapshot of the durable document owned by the main agent. */
@Serializable
data class MainAgentMemorySnapshot(
    /** Current text of the durable memory document. */
    val content: String,
    /** Version to supply when requesting a conditional replacement. */
    val revision: Long,
    /** Current document size in characters. */
    val size: Int,
    /** Maximum permitted document size in characters. */
    val limit: Int,
)

/** Result of a revision-safe main-agent memory edit. */
sealed interface MainAgentMemoryEditResult {
    /** Successfully saved snapshot. */
    data class Saved(
        /** Snapshot of the document after the successful write. */
        val snapshot: MainAgentMemorySnapshot,
    ) : MainAgentMemoryEditResult

    /** Current snapshot returned when the expected revision is stale. */
    data class Conflict(
        /** Current saved snapshot to consult before retrying against its revision. */
        val snapshot: MainAgentMemorySnapshot,
    ) : MainAgentMemoryEditResult
}

/** Server-owned capability for the main model's durable memory document. */
interface MainAgentMemoryPort {
    /** Returns the current bounded snapshot. */
    fun show(): MainAgentMemorySnapshot

    /** Replaces the document atomically when [expectedRevision] matches. */
    fun edit(
        content: String,
        expectedRevision: Long,
    ): MainAgentMemoryEditResult
}
