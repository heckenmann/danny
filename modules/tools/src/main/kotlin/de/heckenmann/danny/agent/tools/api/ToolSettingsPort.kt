/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Safe UI and active-model settings exposed to tools. */
interface ToolSettingsPort {
    /** Reads the current safe settings snapshot. */
    fun read(): ToolSettings

    /** Applies provided setting values and persists them. */
    fun update(update: ToolSettingsUpdate): ToolSettings
}

/** Safe settings snapshot; secret values are represented only by presence flags. */
data class ToolSettings(
    /** Current base text size used by the desktop UI. */
    val fontSize: Int,
    /** Configured provider for the active model. */
    val provider: String,
    /** Model currently selected within the provider. */
    val model: String,
    /** Configured base endpoint for OpenAI-compatible requests. */
    val openAiBaseUrl: String,
    /** Whether an API key is configured; does not expose its value. */
    val openAiApiKeyConfigured: Boolean,
    /** Configured request timeout in seconds. */
    val timeoutSeconds: Int,
    /** Current explicit UI scale percentage, when set. */
    val uiScalePercent: Int?,
)

/** Optional settings supplied by the UI tool. */
data class ToolSettingsUpdate(
    /** Replacement base text size, or null to leave it unchanged. */
    val fontSize: Int? = null,
    /** Replacement model provider, when supplied. */
    val provider: String? = null,
    /** Replacement model identifier, when supplied. */
    val model: String? = null,
    /** Replacement base endpoint for OpenAI-compatible requests, when supplied. */
    val openAiBaseUrl: String? = null,
    /** Replacement UI scale percentage when supplied. */
    val uiScalePercent: Int? = null,
)
