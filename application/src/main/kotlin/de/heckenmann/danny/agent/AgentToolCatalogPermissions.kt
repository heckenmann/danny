/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.config

import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.agent.ToolId

/** Builds the list of eligible existing sub-agents for each registered tool, not a permission grant. */
internal fun AgentToolConfigService.catalogWorkers(
    agents: List<SubAgent>,
    registered: Set<ToolId>,
    availability: ToolAvailabilitySnapshot = toolAvailability(),
): Map<ToolId, List<String>> =
    buildMap<ToolId, MutableList<String>> {
        for (agent in agents) {
            for (tool in discoverableToolsFor(agent, registered, availability)) {
                getOrPut(tool, ::mutableListOf).add(agent.id)
            }
        }
    }
