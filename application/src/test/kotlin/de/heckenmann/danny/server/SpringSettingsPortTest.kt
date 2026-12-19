/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.config.ThemeMode
import de.heckenmann.danny.knowledge.MainAgentLongTermMemory
import de.heckenmann.danny.knowledge.MainAgentLongTermMemoryStore
import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.protocol.SettingsSnapshot
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import de.heckenmann.danny.protocol.ThemeMode as ProtocolThemeMode

/** Verifies that settings exposed to the UI are read from and written to the server bean. */
class SpringSettingsPortTest {
    @Test
    fun `saving settings preserves the explicit direct OAuth mode and credential reference`() {
        val catalog = mockk<ProviderCatalogService>(relaxed = true)
        val port = SpringSettingsPort(AppConfigBean(), catalog, memoryStore(), mockk(relaxed = true), mockk())
        val provider =
            ProviderProfile(
                "direct",
                "Direct",
                ProviderAdapter.CODEX_DIRECT,
                "https://api.openai.com",
                defaultModel = "selected",
                models = listOf(ProviderModel("selected")),
                directAuthMode = de.heckenmann.danny.protocol.DirectProviderAuthMode.CHATGPT_OAUTH,
                credentialReference = "opaque-reference",
            )

        port.save(
            SettingsSnapshot(providerId = "direct", modelId = "selected"),
            ProviderConfiguration(listOf(provider), "direct", "selected"),
        )

        verify {
            catalog.replaceConfiguration(
                match { configuration ->
                    configuration.providers.single().let { saved ->
                        saved.directAuthMode == de.heckenmann.danny.agent.provider.DirectProviderAuthMode.CHATGPT_OAUTH &&
                            saved.credentialReference == "opaque-reference" &&
                            saved.apiKey.isEmpty()
                    }
                },
                allowCreate = false,
            )
        }
    }

    @Test
    fun `snapshot reflects persisted server configuration`() {
        val config = AppConfigBean()
        config.llmProvider = "openai"
        config.openAiModel = "gpt-test"
        config.uiThemeMode = ThemeMode.DARK
        config.uiScalePercent = 125
        config.queueFlushMode = "ALL"
        val catalog = mockk<ProviderCatalogService>()
        every { catalog.activeProviderId() } returns "openai"
        every { catalog.activeModelId() } returns "gpt-test"

        val snapshot = SpringSettingsPort(config, catalog, memoryStore(), mockk(relaxed = true), mockk()).snapshot()

        assertEquals("openai", snapshot.providerId)
        assertEquals("gpt-test", snapshot.modelId)
        assertEquals(ProtocolThemeMode.DARK, snapshot.uiThemeMode)
        assertEquals(125, snapshot.uiScalePercent)
        assertEquals("ALL", snapshot.queueFlushMode)
    }

    @Test
    fun `save writes the complete settings snapshot to the server bean`() {
        val config = AppConfigBean()
        val catalog = mockk<ProviderCatalogService>(relaxed = true)
        val port = SpringSettingsPort(config, catalog, memoryStore(), mockk(relaxed = true), mockk())

        port.save(
            SettingsSnapshot(
                providerId = "openai",
                modelId = "gpt-test",
                uiThemeMode = ProtocolThemeMode.LIGHT,
                uiScalePercent = 250,
                queueFlushMode = "ALL",
            ),
        )

        verify(exactly = 0) { catalog.setActiveSelection(any(), any()) }
        assertEquals(ThemeMode.LIGHT, config.uiThemeMode)
        assertEquals(200, config.uiScalePercent)
        assertEquals("ALL", config.queueFlushMode)
    }

    @Test
    fun `save persists a staged provider configuration with its settings draft`() {
        val config = AppConfigBean()
        val catalog = mockk<ProviderCatalogService>(relaxed = true)
        val port = SpringSettingsPort(config, catalog, memoryStore(), mockk(relaxed = true), mockk())
        val provider =
            ProviderProfile(
                id = "openai",
                name = "OpenAI",
                adapter = ProviderAdapter.OPENAI_COMPATIBLE,
                baseUrl = "https://api.openai.com",
                models = listOf(ProviderModel("gpt-test")),
            )

        port.save(
            SettingsSnapshot(providerId = "openai", modelId = "gpt-test", favoriteModels = listOf("gpt-test")),
            ProviderConfiguration(listOf(provider), "openai", "gpt-test"),
        )

        verify {
            catalog.replaceConfiguration(
                match { configuration ->
                    configuration.providerId == "openai" &&
                        configuration.modelId == "gpt-test" &&
                        configuration.providers.single().id == "openai"
                },
                allowCreate = false,
            )
        }
        assertEquals("gpt-test", config.favoriteModels)
    }

    @Test
    fun `saving a staged provider preserves user capability overrides`() {
        val catalog = mockk<ProviderCatalogService>(relaxed = true)
        val port = SpringSettingsPort(AppConfigBean(), catalog, memoryStore(), mockk(relaxed = true), mockk())
        val manuallyConfigured =
            ProviderModel(
                id = "custom-vision",
                capabilities = setOf("chat", "vision"),
                capabilitiesComplete = true,
                capabilitiesOverridden = true,
                capabilityOverrides = mapOf("tools" to false),
            )
        val profile =
            ProviderProfile(
                id = "custom",
                name = "Custom",
                adapter = ProviderAdapter.OPENAI_COMPATIBLE,
                baseUrl = "https://example.test",
                models = listOf(manuallyConfigured),
            )

        port.save(
            SettingsSnapshot(providerId = "custom", modelId = "custom-vision"),
            ProviderConfiguration(listOf(profile), "custom", "custom-vision"),
        )

        verify {
            catalog.replaceConfiguration(
                match { configuration ->
                    configuration.providers.single().models.single().let { model ->
                        model.capabilities == setOf("chat", "vision") &&
                            model.capabilitiesComplete &&
                            model.capabilitiesOverridden &&
                            model.capabilityOverrides == mapOf("tools" to false)
                    }
                },
                allowCreate = false,
            )
        }
    }

    @Test
    fun `save rejects a memory limit lower than the stored document`() {
        val port =
            SpringSettingsPort(AppConfigBean(), mockk(relaxed = true), memoryStore("x".repeat(1_001)), mockk(relaxed = true), mockk())

        val error = assertFailsWith<IllegalArgumentException> { port.save(SettingsSnapshot(maxMainAgentMemoryChars = 1_000)) }

        assertEquals("Main-agent memory has 1001 characters; reduce it before lowering the limit below that size", error.message)
    }

    private fun memoryStore(content: String = ""): MainAgentLongTermMemoryStore =
        mockk {
            every { snapshot() } returns MainAgentLongTermMemory(content, content.length, 0, java.time.Instant.EPOCH)
        }
}
