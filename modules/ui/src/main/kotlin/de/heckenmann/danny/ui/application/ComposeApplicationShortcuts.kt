/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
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
import de.heckenmann.danny.ui.workspace.rail.panelIdForShortcutDigit

internal fun KeyEvent.workspaceShortcutDigit(): Int? {
    if (type != KeyEventType.KeyDown || (!isMetaPressed && !isCtrlPressed)) return null
    return when (key) {
        Key.One -> 1
        Key.Two -> 2
        Key.Three -> 3
        Key.Four -> 4
        Key.Five -> 5
        Key.Six -> 6
        Key.Eight -> 8
        else -> null
    }
}

internal fun KeyEvent.isCommandPaletteShortcut(): Boolean = type == KeyEventType.KeyDown && (isMetaPressed || isCtrlPressed) && key == Key.K

/** Routes shell-level key presses without intercepting unrelated composer input. */
internal fun handleWorkspaceShortcut(
    event: KeyEvent,
    openCommandPalette: () -> Unit,
    toggleWindow: (String) -> Unit,
): Boolean {
    if (event.isCommandPaletteShortcut()) {
        openCommandPalette()
        return true
    }
    val digit = event.workspaceShortcutDigit() ?: return false
    panelIdForShortcutDigit(digit)?.let(toggleWindow)
    return true
}
