/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent

/** Preserves modifiers from the initiating click even when double-click detection delays delivery. */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.workspaceSelectionClickable(
    select: (WorkspaceSelectionGesture) -> Unit,
    open: (() -> Unit)?,
): Modifier {
    val press = remember { WorkspaceSelectionPress() }
    val focus = remember { FocusRequester() }
    return onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Initial) { event ->
        if (event.buttons.isPrimaryPressed) {
            val keys = event.keyboardModifiers
            press.gesture =
                when {
                    keys.isShiftPressed -> WorkspaceSelectionGesture.RANGE
                    keys.isCtrlPressed || keys.isMetaPressed -> WorkspaceSelectionGesture.TOGGLE
                    else -> WorkspaceSelectionGesture.REPLACE
                }
        }
    }.onPreviewKeyEvent {
        press.gesture = WorkspaceSelectionGesture.REPLACE
        false
    }.focusRequester(focus)
        .combinedClickable(
            onClick = {
                val gesture = press.gesture
                press.gesture = WorkspaceSelectionGesture.REPLACE
                focus.requestFocus()
                select(gesture)
            },
            onDoubleClick =
                open?.let { activate ->
                    {
                        val gesture = press.gesture
                        press.gesture = WorkspaceSelectionGesture.REPLACE
                        if (gesture == WorkspaceSelectionGesture.REPLACE) activate() else select(gesture)
                    }
                },
        )
}

private class WorkspaceSelectionPress {
    var gesture = WorkspaceSelectionGesture.REPLACE
}

/** Handles list-level shortcuts only while a result row or its action has focus. */
internal fun Modifier.workspaceSelectionShortcuts(
    selectAll: () -> Boolean,
    clear: () -> Boolean,
    copy: () -> Boolean,
    cut: () -> Boolean,
    paste: () -> Boolean,
    delete: () -> Boolean,
    rename: () -> Boolean,
): Modifier =
    onPreviewKeyEvent { event ->
        val primary = event.hasPrimaryModifier()
        if (!event.isWorkspaceShortcutEvent()) {
            false
        } else if (primary) {
            when (event.key) {
                Key.A -> selectAll()
                Key.C -> copy()
                Key.X -> cut()
                Key.V -> paste()
                Key.Backspace -> if (event.isMetaPressed) delete() else false
                else -> false
            }
        } else {
            when (event.key) {
                Key.Delete -> delete()
                Key.F2 -> rename()
                Key.Escape -> clear()
                else -> false
            }
        }
    }

private fun KeyEvent.isWorkspaceShortcutEvent(): Boolean = type == KeyEventType.KeyDown && !isAltPressed && !isShiftPressed

private fun KeyEvent.hasPrimaryModifier(): Boolean = isCtrlPressed || isMetaPressed
