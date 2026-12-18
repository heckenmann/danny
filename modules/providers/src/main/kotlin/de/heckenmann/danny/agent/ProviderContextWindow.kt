/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.provider.ProviderProfile

/** Applies provider-reported limits while preserving the caller's configured context policy. */
internal fun ProviderProfile.contextWindow(
    modelId: String,
    current: ContextWindow,
): ContextWindow {
    val modelConfig = models.firstOrNull { it.id == modelId }
    return current.copy(modelLimit = modelConfig?.contextLimit, outputLimit = modelConfig?.outputLimit)
}
