/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import de.heckenmann.danny.protocol.DirectProviderAuthMode
import de.heckenmann.danny.protocol.MainAgentMemoryPort
import de.heckenmann.danny.protocol.MainAgentMemorySnapshot
import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.ui.conversation.models.ConversationModelPicker
import de.heckenmann.danny.ui.conversation.models.rememberConversationModelState
import de.heckenmann.danny.ui.settings.agent.AgentSettingsPage
import de.heckenmann.danny.ui.settings.forms.ConversationSettingsPage
import de.heckenmann.danny.ui.settings.navigation.SettingsPageDraft
import de.heckenmann.danny.ui.settings.providers.ProviderManagementPanel
import de.heckenmann.danny.ui.settings.providers.ProviderManagementState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Retains the former overlay scenarios at their new, independently persisted destinations. */
class ComposeProviderSettingsOverlayTest {
    @get:Rule val compose = createComposeRule()
    private val settings = mockk<SettingsPort>(relaxed = true)
    private val providers = mockk<ProviderPort>(relaxed = true)
    private val memory = mockk<MainAgentMemoryPort>()
    private val ollama =
        ProviderProfile(
            "ollama",
            "Ollama",
            ProviderAdapter.OLLAMA,
            "http://localhost",
            defaultModel = "llama",
            models = listOf(ProviderModel("llama")),
        )
    private val codex =
        ProviderProfile(
            "codex",
            "Codex",
            ProviderAdapter.CODEX_CLI,
            "",
            defaultModel = "codex-2",
            models = listOf(ProviderModel("codex-1")),
        )
    private var snapshot = SettingsSnapshot(providerId = "ollama", modelId = "llama", maxParallelSubAgents = 3)

    @Before fun prepare() {
        coEvery { settings.snapshotAsync() } answers { snapshot }
        every { settings.snapshot() } answers { snapshot }
        every { providers.listProviders() } returns listOf(ollama, codex)
        every { memory.snapshot() } returns MainAgentMemorySnapshot("", 0, 12000, 0)
    }

    @Test fun `switching provider details refreshes its catalog without changing the Conversation selection`() {
        coEvery { providers.discoverModels(codex) } returns listOf(ProviderModel("codex-1"), ProviderModel("codex-2"))
        compose.setContent { MaterialTheme { ProviderManagementPanel(settings, providers) } }
        compose.onNodeWithText("Provider settings loaded").assertExists()
        compose.onNodeWithContentDescription("Configure provider: codex").performClick()
        compose.onNodeWithContentDescription("Refresh models").performScrollTo().performClick()
        compose.waitUntil { runCatching { compose.onNodeWithText("Loaded 2 models").assertExists() }.isSuccess }
        compose.onNodeWithText("codex-2").assertExists()
        coVerify(exactly = 1) { providers.discoverModels(codex) }
        verify(exactly = 0) { providers.setActiveSelection(any(), any()) }
        coVerify(exactly = 0) { settings.selectConversationModel(any(), any()) }
    }

    @Test fun `agent instructions and execution limits save without rewriting the provider catalog`() {
        var changed = false
        compose.setContent { MaterialTheme { AgentSettingsPage(settings, memory, SettingsPageDraft()) { changed = true } } }
        compose.onNodeWithContentDescription("Model instruction").performTextInput("Keep answers concise")
        compose.onNodeWithContentDescription("Increase Parallel Experts").performScrollTo().performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil { changed }
        verify {
            settings.saveSection(
                SettingsSection.AGENT,
                match {
                    it.userModelInstruction == "Keep answers concise" &&
                        it.maxParallelSubAgents == 4
                },
            )
        }
        verify(exactly = 0) { settings.save(any(), any()) }
        verify(exactly = 0) { providers.replaceProfiles(any(), any()) }
    }

    @Test fun `saving keeps the selected new OAuth provider open without rereading the catalog`() {
        val first =
            codex.copy(
                id = "draft-first",
                name = "ChatGPT",
                adapter = ProviderAdapter.CODEX_DIRECT,
                baseUrl = "https://chatgpt.com/backend-api",
                directAuthMode = DirectProviderAuthMode.CHATGPT_OAUTH,
            )
        val second = first.copy(id = "draft-second")
        val savedFirst = first.copy(id = "server-first")
        val savedSecond = second.copy(id = "server-second")
        val before = listOf(ollama, codex)
        val submitted = before + listOf(first, second)
        val committed = before + listOf(savedFirst, savedSecond)
        val state = ProviderManagementState()
        every { providers.listProviders() } returns before andThenThrows IllegalStateException("Catalog read unavailable")
        every { providers.replaceProfiles(submitted, before) } returns
            ProviderConfiguration(committed, ollama.id, ollama.defaultModel)
        compose.setContent { MaterialTheme { ProviderManagementPanel(settings, providers, state) } }
        compose.onNodeWithText("Provider settings loaded").assertExists()
        compose.runOnIdle {
            state.draft = state.draft.copy(providers = submitted, providerId = second.id, modelId = second.defaultModel)
        }
        compose.onNodeWithText("Save the provider before signing in to ChatGPT.").assertExists()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil { runCatching { compose.onNodeWithText("Saved provider settings").assertExists() }.isSuccess }
        compose.onNodeWithText("Save the provider before signing in to ChatGPT.").assertDoesNotExist()
        compose.onNodeWithContentDescription("Continue with ChatGPT").assertExists()
        compose.runOnIdle {
            assertEquals(savedSecond.id, state.draft.providerId)
            assertEquals(ollama.id, state.persisted.providerId)
            assertEquals(committed, state.persisted.providers)
            assertEquals(committed, state.draft.providers)
        }
        verify(exactly = 1) { providers.listProviders() }
    }

    @Test
    fun `catalog update during save is displayed without manual refresh`() {
        val before = listOf(ollama, codex)
        val draft = ollama.copy(id = "draft", name = "New Provider", models = emptyList(), defaultModel = "")
        val saved = draft.copy(id = "server-assigned")
        val loaded = saved.copy(models = listOf(ProviderModel("discovered")))
        val listener = AtomicReference<() -> Unit>()
        val state = ProviderManagementState()
        every { providers.listProviders() } returns before andThen (before + loaded)
        every { providers.addChangeListener(any()) } answers {
            listener.set(firstArg())
            AutoCloseable {}
        }
        every { providers.replaceProfiles(before + draft, before) } answers {
            listener.get().invoke()
            ProviderConfiguration(before + saved, ollama.id, ollama.defaultModel)
        }

        compose.setContent { MaterialTheme { ProviderManagementPanel(settings, providers, state) } }
        compose.onNodeWithText("Provider settings loaded").assertExists()
        compose.runOnIdle {
            state.draft = state.draft.copy(providers = before + draft, providerId = draft.id, modelId = "")
        }
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil(10_000) {
            compose.runOnIdle { state.persisted.providers.any { it.id == saved.id && it.models == loaded.models } }
        }
        compose.runOnIdle {
            val displayed = state.draft.providers.first { it.id == saved.id }
            assertEquals(loaded.models, displayed.models)
            assertEquals(saved.id, state.draft.providerId)
            assertEquals(ollama.id, state.persisted.providerId)
        }
        coVerify(exactly = 0) { providers.discoverModels(any()) }
    }

    @Test fun `conversation setting steppers save only the composition preferences`() {
        compose.setContent { MaterialTheme { ConversationSettingsPage(settings, providers, {}, {}) } }
        compose.onNodeWithText("Conversation").performClick()
        val turnLimit = compose.onNodeWithText("Maximum agent turns")
        turnLimit.performScrollTo().assertTextContains("20")
        compose.onNodeWithText("Model rounds per request", substring = true).assertExists()
        turnLimit.performTextReplacement("32")
        compose.onNodeWithContentDescription("Configure prompt interpolation").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Increase Interpolation context messages").performScrollTo().performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil { runCatching { compose.onNodeWithText("Saved conversation settings").assertExists() }.isSuccess }
        verify {
            settings.saveSection(
                SettingsSection.CONVERSATION,
                match {
                    it.promptInterpolationContextMessages == 9 &&
                        it.maxAgentTurns == 32 &&
                        it.maxParallelSubAgents == 3
                },
            )
        }
    }

    @Test fun `reset button restores unsaved agent instructions`() {
        compose.setContent { MaterialTheme { AgentSettingsPage(settings, memory, SettingsPageDraft()) {} } }
        compose.onNodeWithContentDescription("Model instruction").performTextInput("Unsaved guidance")
        compose.onNodeWithText("Reset changes").performClick()
        compose.waitUntil { runCatching { compose.onNodeWithContentDescription("Model instruction").assertTextEquals("") }.isSuccess }
        compose.onNodeWithContentDescription("Model instruction").performTextInput("Reset verified")
        compose.onNodeWithContentDescription("Model instruction").assertTextEquals("Reset verified")
        verify(exactly = 0) { settings.saveSection(any(), any()) }
    }

    @Test fun `refresh and favorite actions persist through the composer without a settings save`() {
        every { settings.setModelFavorite("llama", true) } answers { snapshot = snapshot.copy(favoriteModels = listOf("llama")) }
        coEvery { providers.refreshModels("ollama") } returns ollama.models
        compose.setContent { MaterialTheme { ConversationModelPicker(rememberConversationModelState(providers, settings)) {} } }
        compose.waitUntil { runCatching { compose.onNodeWithText("llama · Ollama").assertExists() }.isSuccess }
        compose.onNodeWithContentDescription("Select conversation model").performClick()
        compose.onNodeWithContentDescription("Favorite llama").performClick()
        compose.waitUntil { runCatching { compose.onNodeWithContentDescription("Remove llama from favorites").assertExists() }.isSuccess }
        compose.onNodeWithContentDescription("Refresh current provider models").performClick()
        compose.waitUntil { runCatching { coVerify(exactly = 1) { providers.refreshModels("ollama") } }.isSuccess }
        verify { settings.setModelFavorite("llama", true) }
        verify(exactly = 0) { settings.save(any(), any()) }
    }

    @Test fun `provider remove and onboarding actions remain in provider administration`() {
        var onboarding = false
        val state = ProviderManagementState()
        compose.setContent {
            MaterialTheme {
                ProviderManagementPanel(
                    settings,
                    providers,
                    state,
                    onRunOnboarding = { onboarding = true },
                )
            }
        }
        compose.onNodeWithText("Provider settings loaded").assertExists()
        compose.onNodeWithContentDescription("Configure provider: codex").performClick()
        compose.onNodeWithContentDescription("Remove provider").performClick()
        assertTrue(state.draft.providers.none { it.id == "codex" })
        compose.onNodeWithContentDescription("Run onboarding again").performClick()
        assertTrue(onboarding)
        verify(exactly = 0) { settings.save(any(), any()) }
    }
}
