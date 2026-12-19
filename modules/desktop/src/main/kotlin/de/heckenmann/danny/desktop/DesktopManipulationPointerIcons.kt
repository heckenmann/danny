/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import androidx.compose.ui.input.pointer.PointerIcon
import de.heckenmann.danny.ui.components.ManipulationPointerIcons
import java.awt.Cursor

/** Bridges the native cursor types not named by Compose's common API. */
internal val desktopManipulationPointerIcons =
    ManipulationPointerIcons(
        move = PointerIcon(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)),
        resizeHorizontal = PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)),
        resizeBottomEnd = PointerIcon(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR)),
    )
