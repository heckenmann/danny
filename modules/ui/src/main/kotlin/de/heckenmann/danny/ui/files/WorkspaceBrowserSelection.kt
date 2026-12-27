/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

/** Selection gestures independent of the platform keyboard and pointer events. */
internal enum class WorkspaceSelectionGesture {
    REPLACE,
    TOGGLE,
    RANGE,
}

/** Visible row selection and the stable key from which the next range starts. */
internal data class WorkspaceBrowserSelection(
    /** Stable keys of selected visible rows, with iteration in selection order. */
    val keys: Set<String> = emptySet(),
    /** Most recent explicitly chosen range origin, if it is still visible. */
    val anchor: String? = null,
) {
    /** Selects a row using the current visual ordering, never a stale row index. */
    fun select(
        key: String,
        visible: List<String>,
        gesture: WorkspaceSelectionGesture,
    ): WorkspaceBrowserSelection {
        if (key !in visible) return retainVisible(visible.toSet())
        return when (gesture) {
            WorkspaceSelectionGesture.REPLACE -> WorkspaceBrowserSelection(setOf(key), key)
            WorkspaceSelectionGesture.TOGGLE -> {
                val current = retainVisible(visible.toSet())
                val updated = if (key in current.keys) current.keys - key else current.keys + key
                WorkspaceBrowserSelection(updated, key)
            }

            WorkspaceSelectionGesture.RANGE -> selectRange(key, visible)
        }
    }

    /** Reconciles removed or filtered rows without losing selection on an ordinary refresh. */
    fun retainVisible(visible: Set<String>): WorkspaceBrowserSelection =
        copy(keys = keys.intersect(visible), anchor = anchor?.takeIf { it in visible })

    private fun selectRange(
        key: String,
        visible: List<String>,
    ): WorkspaceBrowserSelection {
        val start = visible.indexOf(anchor)
        if (start < 0) return WorkspaceBrowserSelection(setOf(key), key)
        val end = visible.indexOf(key)
        return WorkspaceBrowserSelection(visible.subList(minOf(start, end), maxOf(start, end) + 1).toSet(), anchor)
    }

    companion object {
        /** Selects the visible actionable rows in their visual order. */
        fun all(visible: List<String>): WorkspaceBrowserSelection = WorkspaceBrowserSelection(visible.toSet(), visible.firstOrNull())
    }
}
