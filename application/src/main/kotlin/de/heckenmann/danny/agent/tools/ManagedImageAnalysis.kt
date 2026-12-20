/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolImageAnalysis
import reactor.core.publisher.Mono

/** Runs the same vision model selection for authorized workspace and skill images. */
internal fun interface ManagedImageAnalysis {
    fun analyze(
        image: ByteArray,
        prompt: String,
        agentId: String?,
    ): Mono<ToolImageAnalysis>
}
