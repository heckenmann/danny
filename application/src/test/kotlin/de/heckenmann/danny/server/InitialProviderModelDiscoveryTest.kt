/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderModelConfig
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import de.heckenmann.danny.agent.provider.ProviderProfile as SavedProfile
import de.heckenmann.danny.protocol.ProviderAdapter as ProtocolAdapter
import de.heckenmann.danny.protocol.ProviderModel as ProtocolModel
import de.heckenmann.danny.protocol.ProviderProfile as ProtocolProfile

/** Exercises save, one-shot discovery, and the persisted catalog through the provider port. */
class InitialProviderModelDiscoveryTest {
    @Test
    fun `only the newly saved empty catalog is discovered without changing the active model`() =
        runBlocking {
            KnowledgeDbTestFactory.create("jdbc:h2:mem:initial-provider-discovery").use { db ->
                val catalog = ProviderCatalogService(db.preferenceStore)
                val provider = mockk<LLMProvider>()
                val request = CompletableDeferred<SavedProfile>()
                val response = Sinks.one<List<ProviderModelConfig>>()
                every { provider.getModelConfigsReactive(any<SavedProfile>()) } answers {
                    request.complete(firstArg())
                    response.asMono()
                }
                val discovery = InitialProviderModelDiscovery(catalog, provider, this)
                val port = SpringProviderPort(catalog, provider, initialModelDiscovery = discovery)
                val baseline = port.listProviders()
                val empty = draft("empty")
                val configured = draft("configured").copy(models = listOf(ProtocolModel("manual")))
                val result = port.replaceProfiles(baseline + listOf(empty, configured), baseline)
                val saved = result.providers.first { it.name == empty.name }

                assertNotEquals(empty.id, saved.id)
                val sent = withTimeout(10_000) { request.await() }
                assertEquals(saved.id, sent.id)
                assertEquals(saved.baseUrl, sent.baseUrl)
                assertEquals(emptyList(), port.getProvider(saved.id)?.models)
                assertEquals(Sinks.EmitResult.OK, response.tryEmitValue(listOf(ProviderModelConfig("discovered"))))
                val pending = coroutineContext[Job]!!.children.toList()
                withTimeout(10_000) { pending.joinAll() }

                assertEquals(listOf("discovered"), port.getProvider(saved.id)?.models?.map(ProtocolModel::id))
                val savedConfigured = port.listProviders().first { it.name == configured.name }
                assertEquals(listOf("manual"), savedConfigured.models.map(ProtocolModel::id))
                val restored = ProviderCatalogService(db.preferenceStore)
                assertEquals(listOf("discovered"), restored.getProvider(saved.id)?.models?.map(ProviderModelConfig::id))
                assertEquals(result.providerId, port.activeProviderId())
                assertEquals(result.modelId, port.activeModelId())
                verify(exactly = 1) { provider.getModelConfigsReactive(any<SavedProfile>()) }
            }
        }

    @Test
    fun `unavailable discovery does not roll back creation or retry`() =
        runBlocking {
            KnowledgeDbTestFactory.create("jdbc:h2:mem:failed-initial-provider-discovery").use { db ->
                val catalog = ProviderCatalogService(db.preferenceStore)
                val provider = mockk<LLMProvider>()
                every { provider.getModelConfigsReactive(any<SavedProfile>()) } returns Mono.error(IllegalStateException("Unavailable"))
                val discovery = InitialProviderModelDiscovery(catalog, provider, this)
                val port = SpringProviderPort(catalog, provider, initialModelDiscovery = discovery)
                val baseline = port.listProviders()
                val empty = draft("unavailable")
                val saved = port.replaceProfiles(baseline + empty, baseline).providers.first { it.name == empty.name }
                val pending = coroutineContext[Job]!!.children.toList()
                withTimeout(10_000) { pending.joinAll() }

                assertTrue(assertNotNull(port.getProvider(saved.id)).models.isEmpty())
                verify(exactly = 1) { provider.getModelConfigsReactive(any<SavedProfile>()) }
            }
        }

    private fun draft(suffix: String): ProtocolProfile =
        ProtocolProfile("draft-$suffix", "Provider $suffix", ProtocolAdapter.OPENAI_COMPATIBLE, "https://$suffix.example.invalid")
}
