/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.AgentManager
import de.heckenmann.danny.agent.AgentManagerConstants
import de.heckenmann.danny.agent.ConversationContextPolicy
import de.heckenmann.danny.agent.LLMProvider
import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.conversation.ConversationModelSelection
import de.heckenmann.danny.agent.provider.ProviderAdapter
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.provider.ProviderConfiguration
import de.heckenmann.danny.agent.provider.ProviderModelConfig
import de.heckenmann.danny.agent.provider.ProviderProfile
import de.heckenmann.danny.agent.tools.api.ModelSelectionRequest
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.knowledge.ConversationStore
import de.heckenmann.danny.server.SpringProviderPort
import de.heckenmann.danny.server.SpringSettingsPort
import de.heckenmann.danny.testsupport.DatabaseTest
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import de.heckenmann.danny.testsupport.TestPersistence
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import reactor.test.StepVerifier
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DatabaseTest
class ConversationModelSwitchHistoryTest {
    private lateinit var db: TestPersistence
    private lateinit var manager: AgentManager
    private lateinit var permissions: AgentToolConfigService
    private lateinit var catalog: ProviderCatalogService
    private lateinit var selection: ConversationModelSelection
    private lateinit var adapter: ModelSelectionPortAdapter
    private val provider = mockk<LLMProvider>()
    private val main = mapOf<String, Any>("agent" to "main")
    private val profile =
        ProviderProfile(
            id = "local",
            name = "Local",
            adapter = ProviderAdapter.OLLAMA,
            baseUrl = "https://example.test",
            defaultModel = "old",
            models =
                listOf(
                    ProviderModelConfig("old", name = "Old model", contextLimit = 8192),
                    ProviderModelConfig("new", name = "New model", contextLimit = 16384),
                ),
        )

    @BeforeEach
    fun prepare() {
        db = KnowledgeDbTestFactory.create("jdbc:h2:mem:model-switch-history")
        catalog = ProviderCatalogService(db.preferenceStore)
        catalog.replaceConfiguration(ProviderConfiguration(listOf(profile), "local", "old"))
        permissions = AgentToolConfigService(db.subAgentConfigStore, db.preferenceStore)
        manager = db.createAgentManager(provider)
        selection = ConversationModelSelection(catalog, db.conversationStore, db.transactionalOperator)
        adapter = ModelSelectionPortAdapter(catalog, manager, permissions, provider, selection)
    }

    @AfterEach
    fun close() {
        manager.destroy()
        db.close()
    }

    @Test
    fun `picker and tool write audit entries but no model turns and no duplicates`() =
        runTest {
            val settings =
                SpringSettingsPort(AppConfigBean(db.preferenceStore), catalog, db.mainAgentLongTermMemoryStore, provider, selection)
            val sessionId = AgentManagerConstants.MAIN_SESSION_ID
            val persistedAtRefresh = mutableListOf<Int>()
            val conversationProviders = SpringProviderPort(catalog, provider)
            conversationProviders
                .addChangeListener {
                    persistedAtRefresh +=
                        db.conversationStore
                            .getLatestConversationHistoryPage(sessionId, 20)
                            .records.size
                }.use {
                    settings.selectConversationModel("local", "new")
                    settings.selectConversationModel("local", "new")
                    adapter.execute(ModelSelectionRequest("set", "local", "old"), main).block()
                    adapter.execute(ModelSelectionRequest("set", "local", "old"), main).block()
                    StepVerifier
                        .create(adapter.execute(ModelSelectionRequest("set", modelId = "missing"), main))
                        .expectError(IllegalArgumentException::class.java)
                        .verify()
                }

            val stored = db.conversationStore.getLatestConversationHistoryPage(sessionId, 20).records
            assertEquals(
                listOf("Model switched from Old model to New model.", "Model switched from New model to Old model."),
                stored.map { it.content },
            )
            assertEquals(listOf(1, 2), persistedAtRefresh)
            assertTrue(stored.zipWithNext().all { (first, second) -> first.timelineSequence < second.timelineSequence })
            assertTrue(stored.all { it.role == "system" && it.contextPolicy == ConversationContextPolicy.AUDIT_ONLY })
            assertTrue(stored.all { it.conversationRequestId == null })
            assertTrue(db.conversationStore.getConversationMessagesForContext(sessionId, 20, 20).isEmpty())
            verify { provider wasNot Called }
        }

    @Test
    fun `parallel identical switches store one entry`() {
        Mono
            .whenDelayError(
                selection.select("local", "new").subscribeOn(Schedulers.boundedElastic()),
                selection.select("local", "new").subscribeOn(Schedulers.boundedElastic()),
            ).block()

        val rows = db.conversationStore.getLatestConversationHistoryPage(AgentManagerConstants.MAIN_SESSION_ID, 20).records
        assertEquals(1, rows.size)
        assertEquals("new", catalog.activeModelId())
    }

    @Test
    fun `selection is rolled back when its audit entry cannot be saved`() {
        val history = mockk<ConversationStore>()
        every {
            history.saveConversationMessageReactive(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns Mono.error(IllegalStateException("test write failure"))
        val failingSelection = ConversationModelSelection(catalog, history, db.transactionalOperator)

        StepVerifier
            .create(failingSelection.select("local", "new"))
            .expectErrorMessage("test write failure")
            .verify()
        assertEquals("old", catalog.activeModelId())
    }
}
