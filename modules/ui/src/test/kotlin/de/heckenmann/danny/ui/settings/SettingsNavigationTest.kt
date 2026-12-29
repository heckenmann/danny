/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.MainAgentMemorySnapshot
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.TerminalConsentPort
import de.heckenmann.danny.protocol.TerminalConsentSnapshot
import de.heckenmann.danny.ui.application.ComposePanelServices
import de.heckenmann.danny.ui.application.UpdatePresentationState
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.settings.navigation.SettingsDestination
import de.heckenmann.danny.ui.settings.navigation.SettingsNavigationState
import de.heckenmann.danny.ui.settings.navigation.SettingsWorkspacePanel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings destinations keep draft ownership and independent memory edits intact. */
class SettingsNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `terminal confirmation remains usable with many directory grants in settings`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        val navigation = SettingsNavigationState().apply { destination = SettingsDestination.TERMINAL_ACCESS }
        val modal = mutableStateOf<ComposeModal?>(null)
        val terminal = mockk<TerminalConsentPort>()
        val grants = List(60) { "Project directory $it" }
        val disabled = TerminalConsentSnapshot(false, true, "Server account", grants)
        every { terminal.snapshot() } returns disabled
        every { terminal.setEnabled(true) } returns disabled.copy(enabled = true)
        every { services.settingsNavigation } returns navigation
        every { services.serverTerminalConsent } returns terminal
        every { services.modalRequester } returns ComposeModalRequester { modal.value = it }

        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(680.dp, 440.dp)) {
                    SettingsWorkspacePanel(services)
                    ComposeModalHost(modal.value, onDismiss = { modal.value = null })
                }
            }
        }

        val mode = "Access mode"
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(mode).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(mode).performClick()
        compose.onNodeWithText("Sandboxed").performClick()
        compose.onNodeWithText("Enable terminal on Application server?").assertIsDisplayed()
        compose.onNodeWithText("Agent").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(SettingsDestination.TERMINAL_ACCESS, navigation.destination) }
        compose.onNodeWithText(grants.last()).performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText("I understand and accept the risks.")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText("Enable terminal").assertIsDisplayed().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching { verify(exactly = 1) { terminal.setEnabled(true) } }.isSuccess
        }
    }

    @Test fun `last settings destination stays reachable in a narrow panel`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        val navigation = SettingsNavigationState()
        every { services.settingsNavigation } returns navigation
        every { services.updateState } returns mutableStateOf(UpdatePresentationState())
        coEvery { services.settings.snapshotAsync() } returns SettingsSnapshot()
        every { services.settings.snapshot() } returns SettingsSnapshot()
        every { services.providers.listProviders() } returns emptyList()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(160.dp).height(480.dp)) {
                    SettingsWorkspacePanel(services)
                }
            }
        }

        val lastTab = compose.onAllNodesWithText("Updates")[0]
        lastTab.performScrollTo()
        lastTab.assertIsDisplayed()
        lastTab.performClick()
        lastTab.assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("Check for updates automatically").assertExists()
    }

    @Test
    fun `opening settings fits measured tab strip and preserves later manual resize`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        val navigation = SettingsNavigationState()
        every { services.settingsNavigation } returns navigation
        every { services.updateState } returns mutableStateOf(UpdatePresentationState())
        coEvery { services.settings.snapshotAsync() } returns SettingsSnapshot()
        every { services.settings.snapshot() } returns SettingsSnapshot()
        every { services.providers.listProviders() } returns emptyList()
        var panelWidth by mutableStateOf(160)
        var measuredCount by mutableStateOf(0)
        var measuredWidth = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(panelWidth.dp).height(480.dp)) {
                    SettingsWorkspacePanel(services) { width ->
                        measuredCount++
                        measuredWidth = width
                        panelWidth = width
                    }
                }
            }
        }

        compose.waitUntil(timeoutMillis = 5_000) { measuredCount == 1 && measuredWidth > 160 }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
                .fetchSemanticsNodes()
                .single()
                .config[SemanticsProperties.HorizontalScrollAxisRange]
                .maxValue() == 0f
        }
        SettingsDestination.entries.forEach { destination ->
            val bounds =
                compose
                    .onAllNodesWithText(destination.label)
                    .fetchSemanticsNodes()
                    .first()
                    .boundsInRoot
            val panelWidthPx = with(compose.density) { panelWidth.dp.toPx() }
            assertTrue(bounds.left >= 0f && bounds.right <= panelWidthPx && bounds.width > 0f)
        }
        compose.runOnIdle { assertEquals(measuredWidth, panelWidth) }

        compose.runOnIdle { panelWidth = 160 }
        compose.runOnIdle {
            assertEquals(160, panelWidth)
            assertEquals(1, measuredCount)
        }
    }

    @Test fun `switching destinations preserves unsaved agent instructions and memory while hiding unrelated controls`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        val navigation = SettingsNavigationState()
        every { services.settingsNavigation } returns navigation
        every { services.updateState } returns mutableStateOf(UpdatePresentationState())
        coEvery { services.settings.snapshotAsync() } returns SettingsSnapshot()
        every { services.mainAgentMemory.snapshot() } returns MainAgentMemorySnapshot("", 0, 12000, 0)
        every { services.providers.listProviders() } returns emptyList()
        compose.setContent { MaterialTheme { SettingsWorkspacePanel(services) } }
        compose.onNodeWithText("Agent").performClick()
        compose.onNodeWithContentDescription("Model instruction").performTextInput("Retained instruction")
        compose.onNodeWithText("Durable model reference").performTextInput("Retained memory")
        compose.onNodeWithText("Providers").performClick()
        compose.onNodeWithContentDescription("Model instruction").assertDoesNotExist()
        compose.onNodeWithText("Durable model reference").assertDoesNotExist()
        compose.onNodeWithText("Agent").performClick()
        compose.onNodeWithContentDescription("Model instruction").assertTextContains("Retained instruction")
        compose.onNodeWithText("Retained memory").performScrollTo().assertExists()
        compose.onNodeWithText("Updates").performClick()
        compose.onNodeWithContentDescription("Model instruction").assertDoesNotExist()
        compose.runOnIdle { navigation.destination = SettingsDestination.PROVIDERS }
        compose.onNodeWithContentDescription("Add provider").assertExists()
    }

    @Test fun `an unfinished provider form survives switching settings destinations`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        val navigation = SettingsNavigationState()
        every { services.settingsNavigation } returns navigation
        every { services.updateState } returns mutableStateOf(UpdatePresentationState())
        coEvery { services.settings.snapshotAsync() } returns SettingsSnapshot()
        every { services.settings.snapshot() } returns SettingsSnapshot()
        every { services.providers.listProviders() } returns emptyList()
        compose.setContent { MaterialTheme { SettingsWorkspacePanel(services) } }
        compose.onNodeWithText("Providers").performClick()
        compose.waitUntil {
            runCatching { compose.onNodeWithText("Provider settings loaded").assertExists() }.isSuccess
        }
        compose.onNodeWithContentDescription("Add provider").performClick()
        compose.onNodeWithText("Name").performTextReplacement("Unfinished profile")
        compose.onNodeWithText("Base URL").performTextReplacement("https://example.invalid")
        compose.onNodeWithText("Appearance").performClick()
        compose.onNodeWithText("Providers").performClick()
        compose.onNodeWithText("Name").assertTextContains("Unfinished profile")
        compose.onNodeWithText("Base URL").assertTextContains("https://example.invalid")
    }
}
