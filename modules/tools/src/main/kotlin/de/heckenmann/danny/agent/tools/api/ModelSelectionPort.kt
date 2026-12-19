/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import kotlinx.serialization.Serializable
import reactor.core.publisher.Mono

/** Stable permission and persistence identity for self-directed model selection. */
const val MODEL_SELECTION_TOOL_ID = "model:selection"

/** Validated request for inspecting or changing the calling agent's model. */
@Serializable
data class ModelSelectionRequest(
    /** Requested operation, such as discovery or changing the selection. */
    val action: String,
    /** Configured provider to inspect or select, when required by the action. */
    val providerId: String? = null,
    /** Model within the provider to inspect or select, when required. */
    val modelId: String? = null,
    /** Zero-based start position for a discovery page. */
    val offset: Int = 0,
    /** Maximum number of discovery entries to return. */
    val limit: Int = 20,
)

/** Effective provider and model of the caller, without credentials or provider options. */
@Serializable
data class AgentModelSelection(
    /** Identity of the agent whose selection is reported. */
    val agentId: String,
    /** Provider currently selected for the calling agent. */
    val providerId: String,
    /** Selected model identifier within that provider. */
    val modelId: String,
)

/** Safe discovery entry for a configured provider or selectable model. */
@Serializable
data class ModelSelectionOption(
    /** Identifier to use in a subsequent selection request. */
    val id: String,
    /** Display label for the provider or model. */
    val name: String,
)

/** Bounded discovery page or acknowledgement of a persisted model selection. */
@Serializable
data class ModelSelectionResult(
    /** Effective or newly persisted selection for the caller. */
    val selection: AgentModelSelection,
    /** Provider or model options on the current discovery page. */
    val items: List<ModelSelectionOption> = emptyList(),
    /** Start position of the options returned on this page. */
    val offset: Int = 0,
    /** Total number of available options before pagination. */
    val total: Int = 0,
    /** When the persisted selection begins to affect execution. */
    val effectiveFrom: String = "next_agent_request",
)

/** Server-owned, caller-scoped model selection using trusted tool execution metadata. */
fun interface ModelSelectionPort {
    /** Authorizes the caller and executes a bounded query or persisted selection change. */
    fun execute(
        request: ModelSelectionRequest,
        context: Map<String, Any>,
    ): Mono<ModelSelectionResult>
}
