/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** Handles Alt+Up only while focus is inside the workspace results and a parent exists. */
internal fun Modifier.workspaceParentShortcut(
    hasParent: Boolean,
    openParent: () -> Unit,
): Modifier =
    onPreviewKeyEvent { event ->
        val goUp =
            hasParent &&
                event.type == KeyEventType.KeyDown &&
                event.key == Key.DirectionUp &&
                event.isAltPressed &&
                !event.isCtrlPressed &&
                !event.isMetaPressed &&
                !event.isShiftPressed
        if (goUp) openParent()
        goUp
    }
