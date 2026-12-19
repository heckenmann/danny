/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.model

import kotlinx.serialization.Serializable

/** Provider-neutral model features used for explicit, independently configurable agent work. */
@Serializable
enum class ModelCapability {
    CHAT,
    VISION,
    AUDIO_INPUT,
    AUDIO_OUTPUT,
    IMAGE_GENERATION,
    EMBEDDING,
    TOOLS,
    ;

    /** Maps provider metadata to the capabilities understood by the application. */
    companion object {
        /** Normalizes provider-reported capability strings without dropping unknown metadata. */
        fun fromProviderValue(raw: String): ModelCapability? = entries.firstOrNull { it.name.lowercase() == capabilityKey(raw) }
    }
}
