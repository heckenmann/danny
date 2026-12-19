/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.MainAgentToolSetting
import de.heckenmann.danny.protocol.ToolDefinition
import de.heckenmann.danny.ui.settings.agent.MainAgentToolsSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

class MainAgentToolsSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a newly registered tool appears and saves without a hardcoded UI entry`() {
        val port = mockk<AgentPort>()
        val tool = MainAgentToolSetting(ToolDefinition("example:new", "A newly registered tool"), false)
        every { port.mainAgentTools() } returns listOf(tool) andThen listOf(tool.copy(selected = true))
        every { port.setMainAgentTool(tool.definition.id, true) } returns Unit

        compose.setContent { MaterialTheme { MainAgentToolsSettings(port) } }
        compose.waitUntil { runCatching { compose.onNodeWithText("A newly registered tool").assertExists() }.isSuccess }
        val toggle = compose.onNodeWithContentDescription(tool.definition.id)
        toggle.performClick()
        compose.waitUntil { runCatching { toggle.assertIsOn() }.isSuccess }
        verify(exactly = 1) { port.setMainAgentTool(tool.definition.id, true) }
    }
}
