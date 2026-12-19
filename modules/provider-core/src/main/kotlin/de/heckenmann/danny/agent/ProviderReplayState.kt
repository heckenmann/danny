/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import kotlinx.serialization.Serializable

/** Provider-owned replay data, kept separate from display text, diagnostics, and telemetry. */
@Serializable
data class ProviderReplayState(
    /** Format identifier that determines how replay parts are interpreted. */
    val format: String,
    /** Provider profile that produced these replay parts. */
    val providerProfileId: String,
    /** Model identifier associated with the recorded provider output. */
    val modelId: String,
    /** Encoded provider parts to replay without flattening them into message text. */
    val partsJson: String,
) {
    override fun toString(): String = "ProviderReplayState(redacted)"
}
