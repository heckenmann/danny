/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.ProviderConfiguration
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.protocol.SettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CanvasSettingsContentTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `cancel discards the draft`() {
        val port = RecordingSettingsPort()
        var dismissed = false
        compose.setContent { CanvasSettingsContent(port) { dismissed = true } }

        compose.onNodeWithTag("Canvas auto-open checkbox").performClick()
        compose.onNodeWithText("Cancel").performClick()

        compose.runOnIdle {
            assertEquals(emptyList<SettingsSection>(), port.savedSections)
            assertEquals(true, dismissed)
        }
    }

    @Test
    fun `save persists an explicit off value`() {
        val port = RecordingSettingsPort()
        var dismissed = false
        compose.setContent { CanvasSettingsContent(port) { dismissed = true } }

        compose.onNodeWithTag("Canvas auto-open checkbox").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { port.savedSections.isNotEmpty() }

        compose.runOnIdle {
            assertEquals(listOf(SettingsSection.CANVAS), port.savedSections)
            assertEquals(false, port.saved?.autoOpenCanvasOnModelDraw)
            assertEquals(true, dismissed)
        }
    }
}

private class RecordingSettingsPort : SettingsPort {
    @Volatile
    var saved: SettingsSnapshot? = null

    @Volatile
    var savedSections: List<SettingsSection> = emptyList()

    override fun snapshot() = SettingsSnapshot()

    override fun save(
        settings: SettingsSnapshot,
        providerConfiguration: ProviderConfiguration?,
    ) = Unit

    override fun saveSection(
        section: SettingsSection,
        settings: SettingsSnapshot,
    ) {
        saved = settings
        savedSections = savedSections + section
    }

    override fun addChangeListener(listener: (SettingsSnapshot) -> Unit): AutoCloseable = AutoCloseable {}
}
