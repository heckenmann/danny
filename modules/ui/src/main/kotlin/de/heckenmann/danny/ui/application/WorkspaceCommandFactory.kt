/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application
import de.heckenmann.danny.protocol.ProjectMetadata
import de.heckenmann.danny.ui.workspace.ComposeWorkspaceWindow
import de.heckenmann.danny.ui.workspace.rail.*
import de.heckenmann.danny.ui.workspace.rail.ComposeCommand

/** Creates command-palette actions for opening workspace panels and closing the application. */
internal fun workspaceCommands(
    windows: List<ComposeWorkspaceWindow>,
    activateWindow: (String) -> Unit,
    onCloseApplication: () -> Unit,
): List<ComposeCommand> =
    windows.map { window ->
        ComposeCommand(
            id = "open-${window.id}",
            title = "Open ${window.title}",
            description = window.subtitle,
        ) {
            activateWindow(window.id)
        }
    } +
        ComposeCommand(
            "close-application",
            "Close application",
            "Close ${ProjectMetadata.DISPLAY_NAME} and persist workspace state",
            onCloseApplication,
        )
