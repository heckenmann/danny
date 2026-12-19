/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.orchestration

import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.SubAgent
import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.todo.TodoManager

/** Wires current effective capabilities into the production planner without changing test defaults. */
internal fun configuredTaskPlanner(
    todos: TodoManager,
    agents: Map<String, SubAgent>,
    provider: LLMProvider,
    tools: AgentToolConfigService,
): AutonomousTaskPlanner =
    AutonomousTaskPlanner(
        todoManager = todos,
        subAgents = agents,
        llmProvider = provider,
        agentToolConfigService = tools,
        operationReady = tools::supportsOperation,
        registeredTools = tools::registeredTools,
    )
