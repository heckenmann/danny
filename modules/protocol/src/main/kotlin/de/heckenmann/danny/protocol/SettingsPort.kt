/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.model.DEFAULT_MAX_AGENT_TURNS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Runtime and presentation settings exchanged with the application. */
interface SettingsPort {
    /** Reads the current settings snapshot. */
    fun snapshot(): SettingsSnapshot

    /** Reads the current settings snapshot without blocking the presentation dispatcher. */
    suspend fun snapshotAsync(): SettingsSnapshot = withContext(Dispatchers.IO) { snapshot() }

    /**
     * Persists the supplied settings snapshot and, when provided, the complete provider
     * configuration as one application-level change.
     *
     * @param settings Runtime and presentation settings to persist
     * @param providerConfiguration Optional staged provider and model configuration
     */
    fun save(
        settings: SettingsSnapshot,
        providerConfiguration: ProviderConfiguration? = null,
    )

    /** Persists only the fields owned by one settings section, preserving other concurrent edits. */
    fun saveSection(
        section: SettingsSection,
        settings: SettingsSnapshot,
    ): Unit = throw UnsupportedOperationException("Section-scoped settings updates are unavailable")

    /** Changes only the main-agent selection and adopts a reported positive model context limit. */
    suspend fun selectConversationModel(
        providerId: String,
        modelId: String,
    ): Unit = throw UnsupportedOperationException("Conversation model selection is unavailable")

    /** Updates one model favorite without submitting any other settings fields. */
    fun setModelFavorite(
        modelId: String,
        favorite: Boolean,
    ): Unit = throw UnsupportedOperationException("Model favorites are unavailable")

    /** Registers a listener for settings changes. */
    fun addChangeListener(listener: (SettingsSnapshot) -> Unit): AutoCloseable
}

/** Ownership boundaries for explicit, independently saved settings drafts. */
enum class SettingsSection {
    APPEARANCE,
    CANVAS,
    CONVERSATION,
    AGENT,
    MODEL,
    UPDATES,
}

/** Serializable settings state needed by the Compose shell and panels. */
@Serializable
data class SettingsSnapshot(
    /** Provider selected for the main agent. */
    val providerId: String = "ollama",
    /** Model selected within the main agent's provider. */
    val modelId: String = "",
    /** Whether the desktop follows the system theme or uses an explicit theme. */
    val uiThemeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Configured base text size for the UI. */
    val fontSize: Int = 14,
    /** Explicit interface scale as a percentage, if configured. */
    val uiScalePercent: Int? = null,
    /** Whether workspace panel controls display text labels. */
    val showPanelLabels: Boolean = true,
    /** Configured context window for model requests. */
    val contextLength: Int = 4096,
    /** Configured limit for loading conversation history. */
    val loadLimit: Int = 50,
    /** Maximum number of sub-agents allowed to execute in parallel. */
    val maxParallelSubAgents: Int = 4,
    /** Configured operation timeout in seconds. */
    val timeoutSeconds: Int = 120,
    /** User-provided instruction to include in model context. */
    val userModelInstruction: String = "",
    /** Model identifiers marked as favorites. */
    val favoriteModels: List<String> = emptyList(),
    /** Policy that determines how queued messages are submitted. */
    val queueFlushMode: String = "ONE_BY_ONE",
    /** Maximum size of the main agent's stored memory in characters. */
    val maxMainAgentMemoryChars: Int = 12_000,
    /** Provider configured for rewriting prompts before submission. */
    val promptInterpolationProviderId: String = "",
    /** Model configured for rewriting prompts before submission. */
    val promptInterpolationModelId: String = "",
    /** Whether prompt rewriting runs automatically. */
    val automaticPromptInterpolation: Boolean = false,
    /** Maximum number of recent messages available to prompt interpolation. */
    val promptInterpolationContextMessages: Int = 8,
    /** Whether to offer generated follow-up prompts. */
    val followUpSuggestionsEnabled: Boolean = true,
    /** Idle time in seconds before requesting follow-up suggestions. */
    val followUpSuggestionIdleDelaySeconds: Int = 3,
    /** Number of follow-up suggestions to request. */
    val followUpSuggestionCount: Int = 3,
    /** Whether automatic update checks are enabled. */
    val automaticUpdatesEnabled: Boolean = true,
    /** Whether automatic update checks consider prerelease builds. */
    val includePrereleaseUpdates: Boolean = false,
    /** Configured upper bound on agent turns. */
    val maxAgentTurns: Int = DEFAULT_MAX_AGENT_TURNS,
    /** Whether workspace panels automatically scroll into view when revealed. */
    val autoRevealWorkspacePanels: Boolean = true,
    /** Whether dragging near a workspace edge scrolls the viewport. */
    val workspaceEdgeScrollingEnabled: Boolean = true,
    /** Whether model drawing automatically opens the canvas panel. */
    val autoOpenCanvasOnModelDraw: Boolean = true,
)

/**
 * A complete staged provider catalog together with the main agent selection.
 *
 * The UI keeps this value local until the user explicitly saves the surrounding settings
 * dialog, so editing credentials or selecting another model cannot affect an active request.
 */
@Serializable
data class ProviderConfiguration(
    /** Staged provider profiles to persist together with the selection. */
    val providers: List<ProviderProfile>,
    /** Staged provider selection for the main agent. */
    val providerId: String,
    /** Staged model selection within the chosen provider. */
    val modelId: String,
)

/** Theme selection exposed to the presentation layer. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}
