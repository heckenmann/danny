/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Server-owned editable durable reference document for the main agent. */
interface MainAgentMemoryPort {
    /** Returns the latest memory document and its optimistic revision. */
    fun snapshot(): MainAgentMemorySnapshot

    /** Replaces the document only when [expectedRevision] is current. */
    fun replace(
        content: String,
        expectedRevision: Long,
    ): MainAgentMemoryUpdate
}

/** Durable main-agent memory visible to the presentation and model layers. */
data class MainAgentMemorySnapshot(
    /** Current text of the durable memory document. */
    val content: String,
    /** Length of the stored content as measured against the configured limit. */
    val contentLength: Int,
    /** Maximum allowed length for a replacement document. */
    val limit: Int,
    /** Optimistic revision required by the next replacement request. */
    val revision: Long,
)

/** Result of an optimistic durable-memory update. */
sealed interface MainAgentMemoryUpdate {
    /** A replacement committed successfully. */
    data class Saved(
        /** Document and revision after the successful replacement. */
        val snapshot: MainAgentMemorySnapshot,
    ) : MainAgentMemoryUpdate

    /** A replacement was rejected because the document changed concurrently. */
    data class Conflict(
        /** Latest document and revision returned after rejecting a stale replacement. */
        val snapshot: MainAgentMemorySnapshot,
    ) : MainAgentMemoryUpdate
}
