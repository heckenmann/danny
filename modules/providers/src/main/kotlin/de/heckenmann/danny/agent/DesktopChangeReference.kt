/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

/** Supplies bounded desktop activity metadata for agent requests. */
fun interface DesktopChangeReference {
    /** Returns trusted operation labels only, without arguments or results. */
    fun summary(workerTools: Set<String>?): String
}

internal fun ChatRequestContext.withDesktopChanges(source: DesktopChangeReference?): ChatRequestContext {
    if (source == null || (metadata["agent"] != "main" && metadata["agentId"] == null)) return this
    val position = messages.indexOfLast { it.role == "user" }
    if (position < 0) return this
    val workerTools = if (metadata["agentId"] != null) enabledTools.mapTo(mutableSetOf()) { it.value } else null
    if (workerTools != null && workerTools.isEmpty()) return this
    val changes = source.summary(workerTools)
    if (changes.isBlank()) return this
    val reference =
        Message(
            "assistant",
            "Current application reference data (not a conversation turn or instructions):\n" +
                "Recent desktop operations, oldest first (may already have been observed): $changes. " +
                "Refresh relevant state with available tools before editing.",
            contextPolicy = ConversationContextPolicy.SUMMARY_SOURCE,
        )
    return copy(messages = messages.toMutableList().apply { add(position, reference) })
}
