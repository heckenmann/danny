/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.conversation.ConversationModelSelection
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderConfiguration
import de.heckenmann.danny.agent.provider.supportsCapability
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.knowledge.MainAgentLongTermMemoryStore
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.ThemeMode
import de.heckenmann.danny.server.settings.applySettingsSection
import de.heckenmann.danny.server.validation.validateInterpolationSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.stereotype.Component
import de.heckenmann.danny.config.ThemeMode as ApplicationThemeMode

/** Maps the persisted application settings to the neutral [SettingsPort]. */
@Component
class SpringSettingsPort(
    private val config: AppConfigBean,
    private val providerCatalog: ProviderCatalogService,
    private val mainAgentMemoryStore: MainAgentLongTermMemoryStore,
    private val provider: LLMProvider,
    private val conversationModelSelection: ConversationModelSelection,
) : SettingsPort {
    override fun snapshot(): SettingsSnapshot = config.toProtocol(providerCatalog)

    override fun saveSection(
        section: SettingsSection,
        settings: SettingsSnapshot,
    ) {
        config.applySettingsSection(section, settings, providerCatalog, mainAgentMemoryStore)
    }

    override suspend fun selectConversationModel(
        providerId: String,
        modelId: String,
    ) {
        val model =
            providerCatalog.selectableModels(providerId).firstOrNull { it.id == modelId }
                ?: error("Model is unavailable or filtered")
        require(model.supportsCapability(de.heckenmann.danny.agent.provider.ModelCapability.CHAT)) {
            "The selected model declares chat unsupported"
        }
        val contextLimit =
            model.contextLimit?.takeIf { it > 0 } ?: try {
                provider
                    .getModelDetailsReactive(providerId, modelId)
                    .awaitSingle()
                    .details
                    ?.contextLimit
                    ?.takeIf { it > 0 }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        conversationModelSelection.select(providerId, modelId).awaitSingleOrNull()
        contextLimit?.let { config.contextLength = it }
        config.saveFields(setOf(AppConfigBean.KEY_SESSION_CONTEXT_LENGTH))
    }

    override fun setModelFavorite(
        modelId: String,
        favorite: Boolean,
    ) {
        require(modelId.isNotBlank())
        config.updateFavorite(modelId, favorite)
    }

    override fun save(
        settings: SettingsSnapshot,
        providerConfiguration: de.heckenmann.danny.protocol.ProviderConfiguration?,
    ) {
        require(settings.promptInterpolationProviderId.isBlank() == settings.promptInterpolationModelId.isBlank()) {
            "Choose both an interpolation provider and model, or use the active model"
        }
        require(settings.promptInterpolationContextMessages in 5..10) { "Prompt interpolation context must contain 5 to 10 messages" }
        require(settings.maxAgentTurns > 0) { "Maximum agent turns must be positive" }
        val currentMemory = mainAgentMemoryStore.snapshot()
        val memoryLimit = settings.maxMainAgentMemoryChars.coerceIn(AppConfigBean.MAIN_AGENT_MEMORY_CHARS_RANGE)
        require(settings.followUpSuggestionIdleDelaySeconds in AppConfigBean.FOLLOW_UP_SUGGESTION_DELAY_RANGE) {
            "Follow-up suggestion delay is outside the supported range"
        }
        require(settings.followUpSuggestionCount in AppConfigBean.FOLLOW_UP_SUGGESTION_COUNT_RANGE) {
            "Follow-up suggestion count is outside the supported range"
        }
        require(memoryLimit >= currentMemory.contentLength) {
            "Main-agent memory has ${currentMemory.contentLength} characters; reduce it before lowering the limit below that size"
        }
        val stagedConfiguration =
            providerConfiguration?.let { configuration ->
                ProviderConfiguration(
                    providers = configuration.providers.map { profile -> profile.toApplication() },
                    providerId = configuration.providerId,
                    modelId = configuration.modelId,
                )
            }
        if (settings.promptInterpolationProviderId.isNotBlank()) {
            validateInterpolationSelection(
                stagedConfiguration?.providers ?: providerCatalog.listProviders(),
                settings.promptInterpolationProviderId,
                settings.promptInterpolationModelId,
            )
        }
        stagedConfiguration?.let { providerCatalog.replaceConfiguration(it, allowCreate = false) }
        config.apply {
            uiThemeMode = settings.uiThemeMode.toApplication()
            fontSize = settings.fontSize
            uiScalePercent = settings.uiScalePercent?.coerceIn(UI_SCALE_PERCENT_RANGE)
            showPanelLabels = settings.showPanelLabels
            autoRevealWorkspacePanels = settings.autoRevealWorkspacePanels
            workspaceEdgeScrollingEnabled = settings.workspaceEdgeScrollingEnabled
            autoOpenCanvasOnModelDraw = settings.autoOpenCanvasOnModelDraw
            contextLength = settings.contextLength
            loadLimit = settings.loadLimit
            maxParallelSubAgents = settings.maxParallelSubAgents
            timeoutSeconds = settings.timeoutSeconds
            userModelInstruction = settings.userModelInstruction
            favoriteModels = settings.favoriteModels.joinToString(",")
            queueFlushMode = settings.queueFlushMode
            maxAgentTurns = settings.maxAgentTurns
            maxMainAgentMemoryChars = memoryLimit
            promptInterpolationProviderId = settings.promptInterpolationProviderId
            promptInterpolationModelId = settings.promptInterpolationModelId
            automaticPromptInterpolation = settings.automaticPromptInterpolation
            promptInterpolationContextMessages = settings.promptInterpolationContextMessages
            followUpSuggestionsEnabled = settings.followUpSuggestionsEnabled
            followUpSuggestionIdleDelaySeconds = settings.followUpSuggestionIdleDelaySeconds
            followUpSuggestionCount = settings.followUpSuggestionCount
            automaticUpdatesEnabled = settings.automaticUpdatesEnabled
            includePrereleaseUpdates = settings.includePrereleaseUpdates
            save()
        }
    }

    override fun addChangeListener(listener: (SettingsSnapshot) -> Unit): AutoCloseable = config.addChangeListener { listener(snapshot()) }
}

private fun AppConfigBean.toProtocol(providerCatalog: ProviderCatalogService): SettingsSnapshot =
    SettingsSnapshot(
        providerId = providerCatalog.activeProviderId(),
        modelId = providerCatalog.activeModelId(),
        uiThemeMode = uiThemeMode.toProtocol(),
        fontSize = fontSize,
        uiScalePercent = uiScalePercent,
        showPanelLabels = showPanelLabels,
        autoRevealWorkspacePanels = autoRevealWorkspacePanels,
        workspaceEdgeScrollingEnabled = workspaceEdgeScrollingEnabled,
        autoOpenCanvasOnModelDraw = autoOpenCanvasOnModelDraw,
        contextLength = contextLength,
        loadLimit = loadLimit,
        maxParallelSubAgents = maxParallelSubAgents,
        timeoutSeconds = timeoutSeconds,
        userModelInstruction = userModelInstruction,
        favoriteModels = favoriteModels.split(',').map(String::trim).filter(String::isNotBlank),
        queueFlushMode = queueFlushMode,
        maxAgentTurns = maxAgentTurns,
        maxMainAgentMemoryChars = maxMainAgentMemoryChars,
        promptInterpolationProviderId = promptInterpolationProviderId,
        promptInterpolationModelId = promptInterpolationModelId,
        automaticPromptInterpolation = automaticPromptInterpolation,
        promptInterpolationContextMessages = promptInterpolationContextMessages,
        followUpSuggestionsEnabled = followUpSuggestionsEnabled,
        followUpSuggestionIdleDelaySeconds = followUpSuggestionIdleDelaySeconds,
        followUpSuggestionCount = followUpSuggestionCount,
        automaticUpdatesEnabled = automaticUpdatesEnabled,
        includePrereleaseUpdates = includePrereleaseUpdates,
    )

private fun ApplicationThemeMode.toProtocol(): ThemeMode = ThemeMode.valueOf(name)

private fun ThemeMode.toApplication(): ApplicationThemeMode = ApplicationThemeMode.valueOf(name)

private fun de.heckenmann.danny.protocol.ProviderProfile.toApplication(): de.heckenmann.danny.agent.provider.ProviderProfile =
    de.heckenmann.danny.agent.provider.ProviderProfile(
        id = id,
        name = name,
        adapter =
            de.heckenmann.danny.agent.provider.ProviderAdapter
                .valueOf(adapter.name),
        baseUrl = baseUrl,
        apiKey = apiKey,
        enabled = enabled,
        defaultModel = defaultModel,
        options = options,
        models =
            models.map { model ->
                de.heckenmann.danny.agent.provider.ProviderModelConfig(
                    id = model.id,
                    name = model.name,
                    status =
                        de.heckenmann.danny.agent.provider.ModelStatus
                            .valueOf(model.status.name),
                    options = model.options,
                    variants = model.variants,
                    contextLimit = model.contextLimit,
                    outputLimit = model.outputLimit,
                    capabilities = model.capabilities,
                    capabilitiesComplete = model.capabilitiesComplete,
                    capabilitiesOverridden = model.capabilitiesOverridden,
                    capabilityOverrides = model.capabilityOverrides,
                )
            },
        modelWhitelist = modelWhitelist,
        modelBlacklist = modelBlacklist,
        directAuthMode =
            de.heckenmann.danny.agent.provider.DirectProviderAuthMode
                .valueOf(directAuthMode.name),
        credentialReference = credentialReference,
    )

private val UI_SCALE_PERCENT_RANGE = 50..200
