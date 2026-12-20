/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.provider.ModelCapability
import de.heckenmann.danny.agent.tools.api.ToolImageAnalysis
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono

/** Routes image bytes through the existing configured vision capability. */
@Component
internal class ProviderManagedImageAnalysis(
    private val llmProvider: ObjectProvider<LLMProvider>,
    @param:Lazy private val agents: AgentManager? = null,
) : ManagedImageAnalysis {
    override fun analyze(
        image: ByteArray,
        prompt: String,
        agentId: String?,
    ): Mono<ToolImageAnalysis> {
        val provider = llmProvider.getObject()
        val response =
            if (agentId == null) {
                provider.visionReactive(image, prompt)
            } else {
                val agent = checkNotNull(agents?.getSubAgent(agentId)) { "Expert is not available for image analysis." }
                val selection =
                    try {
                        agent.config.modelSelection(ModelCapability.VISION)
                    } catch (_: IllegalArgumentException) {
                        error("Enable the VISION capability and assign a vision model in Expert settings.")
                    }
                provider.visionReactive(
                    image,
                    prompt,
                    selection,
                    useTaskDefault = agent.config.capabilityModels[ModelCapability.VISION].isNullOrBlank(),
                )
            }
        return response.map { ToolImageAnalysis(it.model, it.message.content) }
    }
}
