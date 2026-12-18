/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Explicit desktop RPC arguments for DesktopAgentCreateRequest. */
@Serializable
data class DesktopAgentCreateRequest(
    /** Display name for the new sub-agent. */
    val name: String,
    /** Responsibilities to configure for the new agent. */
    val role: String,
    /** Name of the template supplying initial settings. */
    val templateName: String,
)

/** Explicit desktop RPC arguments for DesktopAgentUpdateRequest. */
@Serializable
data class DesktopAgentUpdateRequest(
    /** Persistent identifier of the agent to update. */
    val id: String,
    /** Replacement display name for the agent. */
    val name: String,
    /** Replacement role describing the agent's responsibilities. */
    val role: String,
    /** Configuration to store with the updated agent. */
    val config: AgentConfig,
)

/** Explicit desktop RPC arguments for DesktopAgentToolSelection. */
@Serializable
data class DesktopAgentToolSelection(
    /** Identifier of the main-agent tool whose selection is changing. */
    val id: String,
    /** Whether the user wants the tool selected. */
    val selected: Boolean,
)
