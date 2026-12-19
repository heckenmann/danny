/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.config

import de.heckenmann.danny.agent.SubAgent

/** Preserves stored template selection and the existing explicit-tool fallback. */
internal fun AgentToolConfigService.resolveTemplateName(agent: SubAgent): String {
    val template = agent.config.templateName?.ifBlank { null }
    if (template != null) return template
    val tools = agent.config.tools
    return defaultConfigs()
        .firstOrNull { config ->
            tools != null && tools.toSet() == config.tools.toSet()
        }?.id ?: "researcher"
}
