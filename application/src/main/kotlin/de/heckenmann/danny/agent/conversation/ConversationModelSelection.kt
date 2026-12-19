/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.conversation

import de.heckenmann.danny.agent.AgentManagerConstants
import de.heckenmann.danny.agent.ConversationContextPolicy
import de.heckenmann.danny.agent.provider.ActiveModelDisplay
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.knowledge.ConversationStore
import org.springframework.stereotype.Service
import org.springframework.transaction.reactive.TransactionalOperator
import reactor.core.publisher.Mono
import java.util.UUID

/** Applies explicit Conversation model switches and persists their display-only timeline events. */
@Service
class ConversationModelSelection(
    private val catalog: ProviderCatalogService,
    private val history: ConversationStore,
    private val transactions: TransactionalOperator,
) {
    /** Selects a model without submitting a conversation request or emitting a turn completion. */
    fun select(
        providerId: String,
        modelId: String,
    ): Mono<Void> =
        transactions.transactional(
            catalog.selectConversationModelReactive(providerId, modelId) { previous, next ->
                history
                    .saveConversationMessageReactive(
                        id = UUID.randomUUID().toString(),
                        sessionId = AgentManagerConstants.MAIN_SESSION_ID,
                        role = "system",
                        content = switchText(previous, next),
                        contextPolicy = ConversationContextPolicy.AUDIT_ONLY,
                    ).then()
            },
        )

    private fun switchText(
        previous: ActiveModelDisplay?,
        next: ActiveModelDisplay,
    ): String {
        if (previous == null) return "Model selected: ${next.modelName}."
        val qualify = previous.providerId != next.providerId || previous.modelName == next.modelName
        val showIds = previous.modelName == next.modelName && previous.providerName == next.providerName
        val before = previous.label(qualify, showIds)
        val after = next.label(qualify, showIds)
        return "Model switched from $before to $after."
    }

    private fun ActiveModelDisplay.label(
        qualify: Boolean,
        showIds: Boolean,
    ): String =
        when {
            showIds -> "$modelName ($providerName, $providerId/$modelId)"
            qualify -> "$modelName ($providerName)"
            else -> modelName
        }
}
