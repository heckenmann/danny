/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Workspace layout operations exposed to the desktop presentation client. */
interface WorkspaceLayoutPort {
    /** Reads persisted or currently live window state. */
    fun report(): WorkspaceLayoutSnapshot

    /** Binds the current desktop geometry to the application runtime. */
    fun bind(
        stage: LayoutSize,
        desktop: LayoutSize,
        windows: List<LayoutWindowState>,
    )

    /** Persists the supplied window state and optionally notifies listeners. */
    fun applyWindowStates(
        states: List<LayoutWindowState>,
        notifyListeners: Boolean = true,
    )

    /** Persists the main window size. */
    fun saveStage(
        stage: LayoutSize,
        position: LayoutPosition? = null,
    )

    /** Registers for layout changes initiated by another client or the server. */
    fun addWindowStateListener(listener: (List<LayoutWindowState>) -> Unit): AutoCloseable
}

/** Current workspace layout snapshot. */
data class WorkspaceLayoutSnapshot(
    /** Main window size, when a live or saved size is available. */
    val stage: LayoutSize? = null,
    /** Main window position, when known. */
    val stagePosition: LayoutPosition? = null,
    /** Available desktop geometry reported by the presentation client. */
    val desktop: LayoutSize? = null,
    /** Latest stored or live state of the workspace panels. */
    val windows: List<LayoutWindowState> = emptyList(),
)

/** Two-dimensional layout size in device-independent transport units. */
data class LayoutSize(
    /** Horizontal extent in device-independent units. */
    val width: Double,
    /** Vertical extent in device-independent units. */
    val height: Double,
)

/** Main application window position in desktop coordinates. */
data class LayoutPosition(
    /** Horizontal position of the window in desktop coordinates. */
    val x: Double,
    /** Vertical position of the window in desktop coordinates. */
    val y: Double,
)

/** Persisted state for one workspace panel. */
data class LayoutWindowState(
    /** Stable identifier used to restore this panel's settings. */
    val id: String,
    /** Position of the panel relative to other workspace panels. */
    val order: Int = 0,
    /** Whether the panel is shown in the workspace. */
    val visible: Boolean = true,
    /** Requested panel width, where zero means no stored preference. */
    val preferredWidth: Double = 0.0,
)
