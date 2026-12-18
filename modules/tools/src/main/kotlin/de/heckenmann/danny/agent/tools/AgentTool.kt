/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import org.springframework.stereotype.Component

/**
 * Marks a provider-neutral tool as a Spring-discovered model tool.
 *
 * Runtime model metadata remains on [DannyTool.definition]. This annotation only
 * controls component discovery and dependency injection.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@Component
annotation class AgentTool
