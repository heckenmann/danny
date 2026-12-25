/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package de.heckenmann.danny.ui.application

import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.rail.workspacePanelShortcutIds
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Unit tests for [defaultWindows] in `ComposeApplicationWindows`.
 */
class ComposeApplicationWindowsTest {
    @Test
    fun `default windows include every shortcut panel plus Tables and About`() {
        val windows = defaultWindows()

        assertEquals(workspacePanelShortcutIds + listOf("tables", "about"), windows.map { it.id })
    }

    @Test
    fun `About panel is reachable from the command palette`() {
        val commands = workspaceCommands(defaultWindows(), activateWindow = {}, onCloseApplication = {})

        assertTrue(commands.any { it.id == "open-about" && it.title == "Open About" })
        assertTrue(commands.any { it.id == "open-tables" && it.title == "Open Tables" })
    }

    @Test
    fun `only chat and todos are visible by default`() {
        val windows = defaultWindows().associateBy { it.id }

        assertTrue(windows.getValue("chat").visible)
        assertTrue(windows.getValue("todos").visible)
        assertFalse(windows.getValue("files").visible)
        assertFalse(windows.getValue("agents").visible)
        assertFalse(windows.getValue("settings").visible)
        assertFalse(windows.getValue("canvas").visible)
        assertFalse(windows.getValue("about").visible)
    }

    @Test
    fun `chat window has stable title and bounds`() {
        val chat = defaultWindows().first { it.id == "chat" }

        assertEquals("Conversation", chat.title)
        assertEquals(520, chat.bounds.width)
        assertEquals(460, chat.bounds.height)
    }
}
