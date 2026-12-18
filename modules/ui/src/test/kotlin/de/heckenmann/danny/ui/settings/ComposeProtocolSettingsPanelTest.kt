/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.ui.components.settingsDraftActionRow
import de.heckenmann.danny.ui.theme.DannyTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

/** Verifies that UI settings are staged locally and can be reset from persisted state. */
class ComposeProtocolSettingsPanelTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `panel renders only UI settings and disabled draft actions`() {
        val settings = settingsPort(SettingsSnapshot())

        composeTestRule.setContent { MaterialTheme { settingsPanel(settings, {}) } }

        composeTestRule.onNodeWithText("Appearance").assertExists()
        composeTestRule.onNodeWithText("Conversation").assertDoesNotExist()
        composeTestRule.onNodeWithText("Save changes").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Reset changes").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Settings loaded").assertExists()
        composeTestRule.onNodeWithText("Provider connection").assertDoesNotExist()
    }

    @Test
    fun `settings draft actions expose a clear secondary reset and primary save`() {
        var resetCount = 0
        var saveCount = 0

        composeTestRule.setContent {
            MaterialTheme {
                settingsDraftActionRow(
                    hasUnsavedChanges = true,
                    saving = false,
                    onReset = { resetCount += 1 },
                    onSave = { saveCount += 1 },
                )
            }
        }

        composeTestRule.onNodeWithText("Reset changes").assertIsEnabled().performClick()
        composeTestRule.onNodeWithText("Save changes").assertIsEnabled().performClick()
        kotlin.test.assertEquals(1, resetCount)
        kotlin.test.assertEquals(1, saveCount)
    }

    @Test
    fun `narrow settings actions remain on one row at maximum font size`() {
        var saved = false
        composeTestRule.setContent {
            DannyTheme(darkTheme = true, fontSize = 24) {
                Box(Modifier.width(250.dp)) {
                    settingsDraftActionRow(
                        hasUnsavedChanges = true,
                        saving = false,
                        onReset = {},
                        onSave = { saved = true },
                    )
                }
            }
        }

        val reset = composeTestRule.onNodeWithContentDescription("Reset changes")
        val save = composeTestRule.onNodeWithContentDescription("Save changes")
        kotlin.test.assertEquals(reset.getUnclippedBoundsInRoot().top, save.getUnclippedBoundsInRoot().top)
        save.assertIsEnabled().performClick()
        composeTestRule.runOnIdle { kotlin.test.assertTrue(saved) }
    }

    @Test
    fun `reset reloads persisted settings without saving the local draft`() {
        val settings = settingsPort(SettingsSnapshot(fontSize = 16))

        composeTestRule.setContent { MaterialTheme { settingsPanel(settings, {}) } }

        composeTestRule.onNodeWithText("Reset changes").assertIsNotEnabled()
        verify(exactly = 0) { settings.save(any()) }
    }

    @Test
    fun `appearance saves through the scoped API instead of replaying a complete snapshot`() {
        val current = SettingsSnapshot(fontSize = 14, contextLength = 20, timeoutSeconds = 120)
        val settings = settingsPort(current)
        composeTestRule.setContent { MaterialTheme { settingsPanel(settings, {}) } }
        composeTestRule.waitUntil { runCatching { composeTestRule.onNodeWithText("Font size").assertExists() }.isSuccess }
        composeTestRule.onNodeWithText("Font size").performTextReplacement("18")
        composeTestRule.onNodeWithContentDescription("Automatically reveal opened panels").performClick()
        verify(exactly = 0) { settings.saveSection(any(), any()) }
        composeTestRule.onNodeWithText("Save changes").performClick()
        composeTestRule.waitUntil {
            runCatching {
                verify(exactly = 1) {
                    settings.saveSection(SettingsSection.APPEARANCE, current.copy(fontSize = 18, autoRevealWorkspacePanels = false))
                }
            }.isSuccess
        }
        verify(exactly = 0) { settings.save(any()) }
    }

    private fun settingsPort(snapshot: SettingsSnapshot): SettingsPort =
        mockk<SettingsPort>(relaxed = true).also { port ->
            every { port.snapshot() } returns snapshot
            coEvery { port.snapshotAsync() } returns snapshot
            every { port.addChangeListener(any()) } returns AutoCloseable { }
        }
}
