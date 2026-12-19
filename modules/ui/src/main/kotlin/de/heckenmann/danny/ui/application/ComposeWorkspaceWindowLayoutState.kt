/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import de.heckenmann.danny.protocol.LayoutWindowState
import de.heckenmann.danny.ui.workspace.ComposeWorkspaceWindow

/** Converts one Compose workspace window into its protocol layout representation. */
internal fun ComposeWorkspaceWindow.toLayoutWindowState(order: Int): LayoutWindowState =
    LayoutWindowState(
        id = id,
        order = order,
        visible = visible,
        preferredWidth = preferredWidth.toDouble(),
    )
