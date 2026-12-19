/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

/** Invocation-owned state retained only until the underlying execution terminates. */
internal data class ActiveLiveToolCall(
    /** Cancellation handle owned by this invocation. */
    val token: ToolCancellationToken,
    /** Initial lifecycle event used to construct current snapshots. */
    val started: ToolCallEvent,
    /** Live session holding the latest presentation state. */
    val session: ToolLiveSession,
) {
    /** Returns a start snapshot without exposing client request handles or raw input credentials. */
    fun snapshot(): ToolCallEvent =
        started.copy(
            liveState = session.snapshot(),
            inputJson = sanitizeToolInputForEvent(started.inputJson, started.toolId),
            context = started.context - ClientDataRequester.METADATA_KEY,
        )
}
