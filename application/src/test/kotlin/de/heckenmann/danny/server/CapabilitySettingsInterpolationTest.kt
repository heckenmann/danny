/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.CancellationToken
import de.heckenmann.danny.agent.ChatRequestContext
import de.heckenmann.danny.agent.ChatResponse
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.Message
import de.heckenmann.danny.agent.provider.ProviderAdapter
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderModelConfig
import de.heckenmann.danny.agent.provider.ProviderProfile
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import io.mockk.every
import io.mockk.mockk
import reactor.core.publisher.Mono
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises configuration validation, persistence and subsequent interpolation as one workflow. */
class CapabilitySettingsInterpolationTest {
    @Test
    fun `invalid selection is rejected before saving and corrected selection reaches interpolation`() {
        KnowledgeDbTestFactory.create("jdbc:h2:mem:capability-settings-interpolation").use { db ->
            val catalog = ProviderCatalogService(db.preferenceStore)
            val model =
                ProviderModelConfig("legacy", capabilities = setOf("vision"), capabilitiesComplete = true, capabilitiesOverridden = true)
            catalog.saveProvider(ProviderProfile("custom", "Custom", ProviderAdapter.CODEX_CLI, "", models = listOf(model)))
            val provider = mockk<LLMProvider>()
            every { provider.chatReactive(any<ChatRequestContext>()) } returns
                Mono.just(ChatResponse("legacy", Message("assistant", "Clarified prompt."), true))
            val providerPort = SpringProviderPort(catalog, provider)
            val config = AppConfigBean(db.preferenceStore)
            val settings =
                SpringSettingsPort(config, catalog, db.mainAgentLongTermMemoryStore, io.mockk.mockk(relaxed = true), io.mockk.mockk())
            val profiles = providerPort.listProviders()
            val selection = ProviderConfiguration(profiles, "custom", model.id)
            val snapshot = SettingsSnapshot(providerId = "custom", modelId = model.id, automaticPromptInterpolation = true)
            val previousProvider = catalog.activeProviderId()
            assertFailsWith<IllegalArgumentException> { settings.save(snapshot, selection) }
            assertEquals(previousProvider, catalog.activeProviderId())
            assertEquals(false, config.automaticPromptInterpolation)
            val corrected =
                profiles.map { profile ->
                    if (profile.id !=
                        "custom"
                    ) {
                        profile
                    } else {
                        profile.copy(models = profile.models.map { it.copy(capabilityOverrides = mapOf("chat" to true)) })
                    }
                }
            settings.save(snapshot, selection.copy(providers = corrected))
            val reloaded = ProviderCatalogService(db.preferenceStore)
            assertEquals(
                mapOf("chat" to true),
                reloaded
                    .getProvider("custom")!!
                    .models
                    .single()
                    .capabilityOverrides,
            )
            assertEquals(
                "Clarified prompt.",
                PromptInterpolationService(
                    provider,
                    reloaded,
                    db.conversationStore,
                    config,
                ).interpolate("clarify it", CancellationToken()).block(),
            )
            val invalidExplicitInterpolation =
                snapshot.copy(
                    promptInterpolationProviderId = "custom",
                    promptInterpolationModelId = model.id,
                )
            assertFailsWith<IllegalArgumentException> { settings.save(invalidExplicitInterpolation, selection) }
            assertEquals(
                mapOf("chat" to true),
                catalog
                    .getProvider("custom")!!
                    .models
                    .single()
                    .capabilityOverrides,
            )
        }
    }
}
