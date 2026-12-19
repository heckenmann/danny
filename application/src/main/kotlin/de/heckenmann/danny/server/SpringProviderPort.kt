/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.ChatRequestContext
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.Message
import de.heckenmann.danny.agent.ModelSelection
import de.heckenmann.danny.agent.ShowResponse
import de.heckenmann.danny.agent.provider.DirectProviderAuthorization
import de.heckenmann.danny.agent.provider.ModelCapability
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderModelConfig
import de.heckenmann.danny.agent.provider.mergeWithExisting
import de.heckenmann.danny.agent.provider.supportsCapability
import de.heckenmann.danny.branding.APP_NAME
import de.heckenmann.danny.protocol.ModelDetails
import de.heckenmann.danny.protocol.ModelStatus
import de.heckenmann.danny.protocol.ProtocolErrorCategory
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.protocol.ProviderSignInResult
import de.heckenmann.danny.protocol.ProviderSignInSession
import de.heckenmann.danny.protocol.TaskModelAssignment
import de.heckenmann.danny.protocol.UserFacingError
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.Base64
import de.heckenmann.danny.agent.provider.ModelStatus as ApplicationModelStatus
import de.heckenmann.danny.agent.provider.ProviderAdapter as ApplicationProviderAdapter
import de.heckenmann.danny.agent.provider.ProviderProfile as ApplicationProviderProfile

/** Maps provider catalog and model discovery to the neutral [ProviderPort]. */
@Component
class SpringProviderPort(
    private val providerCatalog: ProviderCatalogService,
    private val llmProvider: LLMProvider,
    private val authorization: DirectProviderAuthorization? = null,
    private val initialModelDiscovery: InitialProviderModelDiscovery? = null,
) : ProviderPort {
    override fun listProviders(): List<ProviderProfile> =
        protocolBoundary {
            providerCatalog.listProviders().map(ApplicationProviderProfile::toProtocol)
        }

    override fun enabledProviders(): List<ProviderProfile> =
        protocolBoundary {
            providerCatalog.enabledProviders().map(ApplicationProviderProfile::toProtocol)
        }

    override fun getProvider(id: String): ProviderProfile? = protocolBoundary { providerCatalog.getProvider(id)?.toProtocol() }

    override fun selectableModels(providerId: String): List<ProviderModel> =
        protocolBoundary { providerCatalog.selectableModels(providerId).map(ProviderModelConfig::toProtocol) }

    override fun activeProviderId(): String = protocolBoundary { providerCatalog.activeProviderId() }

    override fun activeModelId(): String = protocolBoundary { providerCatalog.activeModelId() }

    override fun setActiveProvider(providerId: String) = protocolBoundary { providerCatalog.setActiveProvider(providerId) }

    override fun setActiveSelection(
        providerId: String,
        modelId: String,
    ) = protocolBoundary { providerCatalog.setActiveSelection(providerId, modelId) }

    override fun saveProvider(profile: ProviderProfile) = protocolBoundary { providerCatalog.updateProvider(profile.toApplication()) }

    override fun replaceProfiles(
        profiles: List<ProviderProfile>,
        expectedProfiles: List<ProviderProfile>,
    ): ProviderConfiguration =
        protocolBoundary {
            val saved =
                providerCatalog.replaceProfiles(
                    profiles.map { it.toApplication() },
                    expectedProfiles.map { it.toApplication() },
                )
            val existingIds = expectedProfiles.map(ProviderProfile::id).toSet()
            saved.providers
                .filter { it.id !in existingIds && it.models.isEmpty() }
                .forEach { initialModelDiscovery?.schedule(it) }
            ProviderConfiguration(saved.providers.map(ApplicationProviderProfile::toProtocol), saved.providerId, saved.modelId)
        }

    override fun taskModelAssignments(): List<TaskModelAssignment> = protocolBoundary { providerCatalog.taskModelAssignmentsToProtocol() }

    override fun replaceTaskModelAssignments(
        assignments: List<TaskModelAssignment>,
        expectedAssignments: List<TaskModelAssignment>,
    ) = protocolBoundary { providerCatalog.replaceTaskModelAssignmentsFromProtocol(assignments, expectedAssignments) }

    override fun deleteProvider(providerId: String): Boolean = protocolBoundary { providerCatalog.deleteProvider(providerId) }

    override suspend fun refreshModels(providerId: String): List<ProviderModel> =
        protocolBoundary {
            val profile = requireNotNull(providerCatalog.getProvider(providerId)) { "Provider is missing" }
            val discovered = llmProvider.getModelConfigsReactive(profile).awaitSingle()
            check(
                providerCatalog.getProvider(providerId) == profile,
            ) { "Provider changed during refresh. Retry with its current configuration." }
            providerCatalog.updateDiscoveredModelConfigs(providerId, discovered)
            selectableModels(providerId)
        }

    override suspend fun discoverModels(profile: ProviderProfile): List<ProviderModel> =
        protocolBoundary {
            val discovered = llmProvider.getModelConfigsReactive(profile.toApplication()).awaitSingle()
            profile.withDiscoveredModels(discovered).selectableModels()
        }

    override suspend fun modelDetails(
        providerId: String,
        modelId: String,
    ): ModelDetails = protocolBoundary { llmProvider.getModelDetailsReactive(providerId, modelId).awaitSingle().toProtocol() }

    /** Performs a bounded live probe without persisting a conversation or exposing tools. */
    override suspend fun probeModelCapability(
        providerId: String,
        modelId: String,
        capability: String,
    ): String =
        protocolBoundary {
            val requested = ModelCapability.valueOf(capability)
            val model =
                providerCatalog.selectableModels(providerId).firstOrNull { it.id == modelId }
                    ?: error("Model '$providerId/$modelId' is not enabled or selectable")
            require(model.supportsCapability(requested)) {
                "Model '$providerId/$modelId' does not declare $requested capability"
            }
            val responds =
                when (requested) {
                    ModelCapability.CHAT ->
                        llmProvider
                            .chatReactive(
                                ChatRequestContext(
                                    messages = listOf(Message("user", "Reply with one short word: OK.")),
                                    provider = providerId,
                                    model = modelId,
                                ),
                            ).map { it.message.content.isNotBlank() }
                    ModelCapability.VISION ->
                        llmProvider
                            .visionReactive(
                                Base64.getDecoder().decode(PROBE_PNG_BASE64),
                                "Briefly describe the color of this image.",
                                ModelSelection(provider = providerId, model = modelId),
                            ).map { it.message.content.isNotBlank() }
                    ModelCapability.EMBEDDING ->
                        llmProvider
                            .embeddingsReactive("$APP_NAME model probe", ModelSelection(provider = providerId, model = modelId))
                            .map { it.isNotEmpty() && it.all(Double::isFinite) }
                    else ->
                        throw ProtocolOperationException(
                            UserFacingError(
                                category = ProtocolErrorCategory.PROVIDER,
                                summary = "Live model probe unavailable",
                                detail =
                                    "A live $requested probe is not yet supported by this provider interface. " +
                                        "Model metadata alone cannot confirm functionality.",
                            ),
                        )
                }.timeout(Duration.ofSeconds(15)).awaitSingle()
            require(responds) { "Model '$providerId/$modelId' returned an empty or invalid response" }
            "$requested model '$providerId/$modelId' responded successfully"
        }

    override fun addChangeListener(listener: () -> Unit): AutoCloseable = providerCatalog.addChangeListener(listener)

    override suspend fun beginDirectSignIn(profile: ProviderProfile): ProviderSignInSession = beginSignIn(profile, staged = false)

    override suspend fun beginStagedDirectSignIn(profile: ProviderProfile): ProviderSignInSession = beginSignIn(profile, staged = true)

    private suspend fun beginSignIn(
        profile: ProviderProfile,
        staged: Boolean,
    ): ProviderSignInSession {
        val result =
            requireNotNull(authorization) { "Direct provider authorization is unavailable" }
                .begin(profile.toApplication(), staged)
                .awaitSingle()
        return ProviderSignInSession(result.id, result.authorizationUrl)
    }

    override suspend fun awaitDirectSignIn(sessionId: String): ProviderSignInResult {
        val result = requireNotNull(authorization) { "Direct provider authorization is unavailable" }.await(sessionId).awaitSingle()
        return ProviderSignInResult(result.credentialReference, result.accountLabel)
    }

    override suspend fun cancelDirectSignIn(sessionId: String) {
        requireNotNull(authorization) { "Direct provider authorization is unavailable" }.cancel(sessionId).awaitSingleOrNull()
    }

    override suspend fun signOutDirectProvider(profile: ProviderProfile): Boolean =
        requireNotNull(authorization) { "Direct provider authorization is unavailable" }.signOut(profile.toApplication()).awaitSingle()

    private companion object {
        const val PROBE_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGP8//8/AwMDEwMDAwMDAwAkBgMB/DXemwAAAABJRU5ErkJggg=="
    }
}

private fun ApplicationProviderProfile.toProtocol(): ProviderProfile =
    ProviderProfile(
        id = id,
        name = name,
        adapter = adapter.toProtocol(),
        baseUrl = baseUrl,
        apiKey = apiKey,
        enabled = enabled,
        defaultModel = defaultModel,
        options = options,
        models = models.map(ProviderModelConfig::toProtocol),
        modelWhitelist = modelWhitelist,
        modelBlacklist = modelBlacklist,
        directAuthMode =
            de.heckenmann.danny.protocol.DirectProviderAuthMode
                .valueOf(directAuthMode.name),
        credentialReference = credentialReference,
    )

private fun ProviderProfile.toApplication(): ApplicationProviderProfile =
    ApplicationProviderProfile(
        id = id,
        name = name,
        adapter = adapter.toApplication(),
        baseUrl = baseUrl,
        apiKey = apiKey,
        enabled = enabled,
        defaultModel = defaultModel,
        options = options,
        models = models.map(ProviderModel::toApplication),
        modelWhitelist = modelWhitelist,
        modelBlacklist = modelBlacklist,
        directAuthMode =
            de.heckenmann.danny.agent.provider.DirectProviderAuthMode
                .valueOf(directAuthMode.name),
        credentialReference = credentialReference,
    )

private fun ProviderProfile.withDiscoveredModels(modelConfigs: List<ProviderModelConfig>): ProviderProfile =
    copy(models = modelConfigs.mergeWithExisting(models.associate { it.id to it.toApplication() }).map(ProviderModelConfig::toProtocol))

private fun ProviderProfile.selectableModels(): List<ProviderModel> =
    models.filter { model ->
        model.id !in modelBlacklist &&
            (modelWhitelist.isEmpty() || model.id in modelWhitelist) &&
            model.status != ModelStatus.DEPRECATED &&
            model.status != ModelStatus.DISABLED
    }

private fun ApplicationProviderAdapter.toProtocol(): ProviderAdapter =
    when (this) {
        ApplicationProviderAdapter.OLLAMA -> ProviderAdapter.OLLAMA
        ApplicationProviderAdapter.OPENAI_COMPATIBLE -> ProviderAdapter.OPENAI_COMPATIBLE
        ApplicationProviderAdapter.CODEX_CLI -> ProviderAdapter.CODEX_CLI
        ApplicationProviderAdapter.CODEX_DIRECT -> ProviderAdapter.CODEX_DIRECT
    }

private fun ProviderAdapter.toApplication(): ApplicationProviderAdapter =
    when (this) {
        ProviderAdapter.OLLAMA -> ApplicationProviderAdapter.OLLAMA
        ProviderAdapter.OPENAI_COMPATIBLE -> ApplicationProviderAdapter.OPENAI_COMPATIBLE
        ProviderAdapter.CODEX_CLI -> ApplicationProviderAdapter.CODEX_CLI
        ProviderAdapter.CODEX_DIRECT -> ApplicationProviderAdapter.CODEX_DIRECT
    }

private fun ProviderModelConfig.toProtocol(): ProviderModel =
    ProviderModel(
        id = id,
        name = name,
        status = status.toProtocol(),
        options = options,
        variants = variants,
        contextLimit = contextLimit,
        outputLimit = outputLimit,
        capabilities = capabilities,
        capabilitiesComplete = capabilitiesComplete,
        capabilitiesOverridden = capabilitiesOverridden,
        capabilityOverrides = capabilityOverrides,
    )

private fun ProviderModel.toApplication(): ProviderModelConfig =
    ProviderModelConfig(
        id = id,
        name = name,
        status = status.toApplication(),
        options = options,
        variants = variants,
        contextLimit = contextLimit,
        outputLimit = outputLimit,
        capabilities = capabilities,
        capabilitiesComplete = capabilitiesComplete,
        capabilitiesOverridden = capabilitiesOverridden,
        capabilityOverrides = capabilityOverrides,
    )

private fun ApplicationModelStatus.toProtocol(): ModelStatus = ModelStatus.valueOf(name)

private fun ModelStatus.toApplication(): ApplicationModelStatus = ApplicationModelStatus.valueOf(name)

private fun ShowResponse.toProtocol(): ModelDetails =
    ModelDetails(
        model = model,
        modifiedAt = modifiedAt,
        family = details?.family,
        parameterSize = details?.parameterSize,
        format = details?.format,
        quantizationLevel = details?.quantizationLevel,
        contextLimit = details?.contextLimit,
        capabilities = details?.capabilities.orEmpty(),
        capabilitiesComplete = details?.capabilitiesComplete ?: false,
        capabilitiesOverridden = details?.capabilitiesOverridden ?: false,
        capabilityOverrides = details?.capabilityOverrides.orEmpty(),
    )
