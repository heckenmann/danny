/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.todo

import de.heckenmann.danny.agent.AgentManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Spring wiring that exposes the AgentManager-owned todo manager as a bean.
 */
@Configuration
class TodoConfiguration {
    /**
     * Returns the shared todo manager so UI panels and services observe the same state.
     *
     * @param agentManager Main orchestration service that owns todo persistence callbacks
     * @return Shared todo manager instance
     */
    @Bean
    fun todoManager(agentManager: AgentManager): TodoManager = agentManager.todoManager
}
