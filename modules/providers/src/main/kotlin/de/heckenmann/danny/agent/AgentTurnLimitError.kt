/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.provider.ProviderUserFacingError
import de.heckenmann.danny.agent.provider.ProviderUserFacingException

internal fun agentTurnLimitReached(maxTurns: Int): ProviderUserFacingException =
    ProviderUserFacingException(
        ProviderUserFacingError(
            summary = "Agent turn limit reached",
            detail = "The model used all $maxTurns turns. Continue in a new message or raise Maximum agent turns in Conversation settings.",
            retryable = false,
        ),
    )
