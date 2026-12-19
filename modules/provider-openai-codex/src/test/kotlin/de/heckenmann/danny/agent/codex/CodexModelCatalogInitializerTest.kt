/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.codex

import de.heckenmann.danny.agent.provider.ProfiledProviderAdapter
import de.heckenmann.danny.agent.provider.ProviderAdapter
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderModelConfig
import de.heckenmann.danny.agent.provider.ProviderProfile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono

/** Verifies that the live Codex catalog is loaded independently from UI visibility. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CodexModelCatalogInitializerTest {
    @Test
    fun `loads the active codex catalog after startup`() =
        runTest {
            val catalog = mockk<ProviderCatalogService>()
            val provider = mockk<ProfiledProviderAdapter>()
            every { catalog.activeProviderId() } returns PROVIDER_ID
            every { catalog.getProvider(PROVIDER_ID) } returns codexProfile()
            every { catalog.updateDiscoveredModelConfigs(PROVIDER_ID, any()) } returns Unit
            every { provider.adapter } returns ProviderAdapter.CODEX_CLI
            every { provider.loadModelsReactive(any()) } returns Mono.just(listOf(ProviderModelConfig(id = "live-model")))

            CodexModelCatalogInitializer(catalog, listOf(provider), this)
                .initializeActiveCodexCatalog()
            advanceUntilIdle()

            verify(exactly = 1) { provider.loadModelsReactive(any()) }
        }

    private fun codexProfile(): ProviderProfile =
        ProviderProfile(id = PROVIDER_ID, name = "Codex", adapter = ProviderAdapter.CODEX_CLI, baseUrl = "")

    private companion object {
        private const val PROVIDER_ID = "codex"
    }
}
