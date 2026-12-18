/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField
import de.heckenmann.danny.model.ModelCapability
import kotlinx.serialization.json.JsonObject

internal val agentCreateToolInput = AnnotatedToolInput(AgentCreateToolInput::class.java)

@ToolInputContract(
    additionalProperties = ToolInputAdditionalProperties.ALLOW,
)
private class AgentCreateToolInput(
    @ToolInputField(required = true)
    val name: String,
    @ToolInputField(required = true)
    val role: String,
    @ToolInputField(defaultValue = "researcher")
    val templateName: String?,
    @ToolInputField(description = "Capabilities to enable, including CHAT. Omit to keep the current or template selection.")
    val enabledCapabilities: List<ModelCapability>?,
    @ToolInputField(description = "Map enabled capabilities to provider::model selections.")
    val capabilityModels: JsonObject?,
)

internal val agentUpdateToolInput = AnnotatedToolInput(AgentUpdateToolInput::class.java)

@ToolInputContract(
    additionalProperties = ToolInputAdditionalProperties.ALLOW,
)
private class AgentUpdateToolInput(
    @ToolInputField(required = true, description = "Existing Expert ID.")
    val id: String,
    @ToolInputField
    val name: String?,
    @ToolInputField
    val role: String?,
    @ToolInputField
    val templateName: String?,
    @ToolInputField(description = "Canonical provider function names from the tool inventory. Omit to retain the selected tools.")
    val tools: List<String>?,
    @ToolInputField(description = "Map of provider-specific options.")
    val options: JsonObject?,
    @ToolInputField
    val timeout: Int?,
    @ToolInputField
    val maxRetries: Int?,
    @ToolInputField
    val memoryLimitMb: Int?,
    @ToolInputField
    val provider: String?,
    @ToolInputField
    val model: String?,
    @ToolInputField
    val temperature: Double?,
    @ToolInputField
    val topP: Double?,
    @ToolInputField
    val maxTokens: Int?,
    @ToolInputField
    val variant: String?,
    @ToolInputField(description = "Capabilities to enable, including CHAT. Omit to keep the current or template selection.")
    val enabledCapabilities: List<ModelCapability>?,
    @ToolInputField(description = "Map enabled capabilities to provider::model selections.")
    val capabilityModels: JsonObject?,
)

internal val agentIdToolInput = AnnotatedToolInput(AgentIdToolInput::class.java)

@ToolInputContract(
    additionalProperties = ToolInputAdditionalProperties.ALLOW,
)
private class AgentIdToolInput(
    @ToolInputField(required = true, description = "ID of the existing Expert.")
    val id: String,
)
