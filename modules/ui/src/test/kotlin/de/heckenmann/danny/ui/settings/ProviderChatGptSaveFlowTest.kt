/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import de.heckenmann.danny.protocol.DirectProviderAuthMode
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.protocol.ProviderSignInResult
import de.heckenmann.danny.protocol.ProviderSignInSession
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.providerCatalogConflictError
import de.heckenmann.danny.ui.settings.providers.ProviderManagementPanel
import de.heckenmann.danny.ui.settings.providers.ProviderManagementState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals

/** Regression coverage through the actual provider settings panel without an external login. */
class ProviderChatGptSaveFlowTest {
    @get:Rule val compose = createComposeRule()

    private val state = ProviderManagementState()
    private val settings = mockk<SettingsPort>()
    private val port = mockk<ProviderPort>(relaxed = true)
    private val local = ProviderProfile("local", "Local model", ProviderAdapter.OLLAMA, "https://local.invalid")
    private val original = ProviderProfile("direct", "Existing provider", ProviderAdapter.CODEX_DIRECT, "https://example.invalid")
    private val stored = AtomicReference(listOf(local, original))
    private val opened = AtomicReference<String>()

    @Test
    fun `converting an existing API-key provider saves the route before opening ChatGPT`() {
        val converted = original.asChatGpt()
        val signedIn = converted.copy(credentialReference = "synthetic-reference")
        val edited = signedIn.copy(name = "Updated after connection")
        render()
        selectDraft(converted)
        compose.onNodeWithContentDescription("Continue with ChatGPT").assertDoesNotExist()
        coVerify(exactly = 0) { port.beginDirectSignIn(any()) }
        compose.onNodeWithText("Save provider settings").performClick()
        awaitText("Step 2 of 2:", substring = true)
        fakeSignIn(converted, signedIn)
        clickSignIn()
        selectDraft(edited)
        compose.onNodeWithText("Save changes").performClick()
        awaitText("Saved provider settings")
        assertEquals(listOf(local, edited), stored.get())
        assertEquals(local.id, state.persisted.providerId)
        coVerify(exactly = 1) { port.beginDirectSignIn(converted) }
    }

    @Test
    fun `creating a ChatGPT provider signs in against the assigned identity`() {
        val draft = original.asChatGpt().copy(id = "draft")
        val assigned = draft.copy(id = "assigned")
        val signedIn = assigned.copy(credentialReference = "synthetic-reference")
        render()
        selectDraft(draft)
        compose.onNodeWithContentDescription("Continue with ChatGPT").assertDoesNotExist()
        compose.onNodeWithText("Save provider settings").performClick()
        awaitText("Step 2 of 2:", substring = true)
        fakeSignIn(assigned, signedIn)
        clickSignIn()
        assertEquals(listOf(local, original, signedIn), stored.get())
        coVerify(exactly = 1) { port.beginDirectSignIn(assigned) }
    }

    @Test
    fun `creating a provider selects the new draft and shows guided save without changing the active model`() {
        render()
        compose.onNodeWithContentDescription("Add provider").performClick()
        compose.onNodeWithText("Name").performTextReplacement("New ChatGPT provider")
        compose.onNodeWithText("OPENAI COMPATIBLE").performClick()
        compose.onNodeWithText("CODEX DIRECT").performClick()
        compose.onNodeWithText("OpenAI API key — Platform billing").performClick()
        compose.onNodeWithText("ChatGPT OAuth — eligible plan usage").performClick()
        compose.onNodeWithText("Create provider").performClick()
        awaitText("Step 1 of 2:", substring = true)
        compose.onNodeWithText("Save provider settings").performClick()
        awaitText("Step 2 of 2:", substring = true)
        compose.onNodeWithContentDescription("Continue with ChatGPT").assertExists()
        assertEquals(local.id, state.persisted.providerId)
        assertEquals("New ChatGPT provider", stored.get().single { it.id == state.draft.providerId }.name)
    }

    @Test
    fun `expired authorization can retry without resaving or changing the profile`() {
        val saved = original.asChatGpt()
        val signedIn = saved.copy(credentialReference = "synthetic-reference")
        stored.set(listOf(local, saved))
        render()
        selectDraft(saved)
        coEvery { port.beginDirectSignIn(saved) } returns
            ProviderSignInSession("expired-session", "https://login.invalid/")
        coEvery { port.awaitDirectSignIn("expired-session") } throws IllegalStateException("Attempt expired")
        awaitText("ChatGPT authorization is required.")
        compose.onNodeWithContentDescription("Continue with ChatGPT").performScrollTo().performClick()
        awaitText("ChatGPT authorization failed.", substring = true)
        assertEquals(listOf(local, saved), stored.get())

        fakeSignIn(saved, signedIn)
        completeSignIn()
        assertEquals(listOf(local, signedIn), stored.get())
        verify(exactly = 0) { port.replaceProfiles(any(), any()) }
    }

    @Test
    fun `catalog conflict preserves an unrelated pending profile edit and requires explicit retry`() {
        val updatedLocally = original.copy(name = "Pending name")
        val changedElsewhere = local.copy(name = "Changed elsewhere")
        render()
        selectDraft(updatedLocally)
        stored.set(listOf(changedElsewhere, original))
        compose.onNodeWithText("Save changes").performClick()
        awaitText(providerCatalogConflictError.summary, substring = true)
        assertEquals(listOf(changedElsewhere, original), stored.get())
        compose.onNodeWithText("Review latest provider settings").performClick()
        awaitText("Latest provider settings loaded.", substring = true)
        compose.runOnIdle { assertEquals(listOf(changedElsewhere, updatedLocally), state.draft.providers) }
        assertEquals(listOf(changedElsewhere, original), stored.get())
        compose.onNodeWithText("Save changes").performClick()
        awaitText("Saved provider settings")
        assertEquals(listOf(changedElsewhere, updatedLocally), stored.get())
    }

    @Test
    fun `overlapping catalog edits are not saved or silently discarded`() {
        val updatedLocally = original.copy(name = "Pending name")
        val changedElsewhere = original.copy(name = "Other name")
        render()
        selectDraft(updatedLocally)
        stored.set(listOf(local, changedElsewhere))
        compose.onNodeWithText("Save changes").performClick()
        awaitText(providerCatalogConflictError.summary, substring = true)
        compose.onNodeWithText("Review latest provider settings").performClick()
        awaitText("The same provider changed elsewhere.", substring = true)
        compose.runOnIdle { assertEquals(updatedLocally, state.draft.providers.last()) }
        assertEquals(listOf(local, changedElsewhere), stored.get())
        verify(exactly = 1) { port.replaceProfiles(any(), any()) }
    }

    private fun render() {
        every { settings.snapshot() } returns SettingsSnapshot(providerId = local.id)
        every { port.listProviders() } answers { stored.get() }
        every { port.getProvider(any()) } answers { stored.get().firstOrNull { it.id == firstArg<String>() } }
        every { port.replaceProfiles(any(), any()) } answers {
            val current = stored.get()
            val expected: List<ProviderProfile> = secondArg()
            if (current != expected) throw ProtocolOperationException(providerCatalogConflictError)
            val proposed: List<ProviderProfile> = firstArg()
            val saved = proposed.map { if (it.id == "draft") it.copy(id = "assigned") else it }
            stored.set(saved)
            ProviderConfiguration(saved, local.id, "")
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides
                    object : UriHandler {
                        override fun openUri(uri: String) {
                            opened.set(uri)
                        }
                    },
            ) {
                MaterialTheme { ProviderManagementPanel(settings, port, state) }
            }
        }
        awaitText("Provider settings loaded")
    }

    private fun selectDraft(profile: ProviderProfile) {
        compose.runOnIdle {
            val profiles = state.draft.providers
            val updated =
                if (profiles.any { it.id == profile.id }) {
                    profiles.map { if (it.id == profile.id) profile else it }
                } else {
                    profiles + profile
                }
            state.draft = state.draft.copy(providers = updated, providerId = profile.id)
        }
    }

    private fun fakeSignIn(
        initial: ProviderProfile,
        connected: ProviderProfile,
    ) {
        coEvery { port.beginDirectSignIn(initial) } returns ProviderSignInSession("synthetic-session", "https://login.invalid/")
        coEvery { port.awaitDirectSignIn("synthetic-session") } coAnswers {
            stored.updateAndGet { profiles -> profiles.map { if (it.id == connected.id) connected else it } }
            ProviderSignInResult(requireNotNull(connected.credentialReference), "Synthetic account")
        }
    }

    private fun clickSignIn() {
        awaitText("ChatGPT authorization is required.")
        completeSignIn()
    }

    private fun completeSignIn() {
        compose.onNodeWithContentDescription("Continue with ChatGPT").performScrollTo().performClick()
        awaitText("Synthetic account authorized. This account selection is saved.")
        assertEquals("https://login.invalid/", opened.get())
    }

    private fun awaitText(
        value: String,
        substring: Boolean = false,
    ) {
        compose.waitUntil(10_000) {
            runCatching { compose.onNodeWithText(value, substring = substring).assertExists() }.isSuccess
        }
    }

    private fun ProviderProfile.asChatGpt(): ProviderProfile =
        copy(
            adapter = ProviderAdapter.CODEX_DIRECT,
            baseUrl = "https://chatgpt.com/backend-api",
            directAuthMode = DirectProviderAuthMode.CHATGPT_OAUTH,
        )
}
