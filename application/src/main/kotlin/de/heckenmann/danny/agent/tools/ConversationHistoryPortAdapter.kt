/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ConversationHistoryEntry
import de.heckenmann.danny.agent.tools.api.ConversationHistoryPort
import de.heckenmann.danny.knowledge.ConversationStore
import org.springframework.stereotype.Component

/**
 * Adapts the Application persistence store to the provider-neutral history tool port.
 */
@Component
class ConversationHistoryPortAdapter(
    private val conversationStore: ConversationStore,
) : ConversationHistoryPort {
    override fun loadPage(
        sessionId: String,
        limit: Int,
        offset: Int,
    ): List<ConversationHistoryEntry> = conversationStore.getConversationMessagesPage(sessionId, limit, offset).map(::toEntry)

    override fun search(
        sessionId: String,
        query: String,
        limit: Int,
    ): List<ConversationHistoryEntry> = conversationStore.searchConversationMessages(sessionId, query, limit).map(::toEntry)

    private fun toEntry(record: de.heckenmann.danny.knowledge.ConversationRecord): ConversationHistoryEntry =
        ConversationHistoryEntry(record.createdAt, record.role, record.content)
}
