/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import org.junit.Test
import kotlin.test.assertEquals

/** Keeps selection stable when rows reorder or disappear during a refresh. */
class WorkspaceBrowserSelectionTest {
    @Test
    fun `toggling preserves other selections and uses the clicked row as the range anchor`() {
        val visible = listOf("a", "b", "c")
        val selected = WorkspaceBrowserSelection().select("a", visible, WorkspaceSelectionGesture.REPLACE)
        val toggled = selected.select("c", visible, WorkspaceSelectionGesture.TOGGLE)

        assertEquals(WorkspaceBrowserSelection(setOf("a", "c"), "c"), toggled)
        assertEquals(WorkspaceBrowserSelection(setOf("a"), "c"), toggled.select("c", visible, WorkspaceSelectionGesture.TOGGLE))
        assertEquals(WorkspaceBrowserSelection(setOf("b", "c"), "c"), toggled.select("b", visible, WorkspaceSelectionGesture.RANGE))
    }

    @Test
    fun `range follows visible order and resets when its anchor disappears`() {
        val visible = listOf("c", "a", "b", "d")
        val selected = WorkspaceBrowserSelection(setOf("a"), "a")

        assertEquals(setOf("c", "a"), selected.select("c", visible, WorkspaceSelectionGesture.RANGE).keys)
        assertEquals(setOf("a", "b", "d"), selected.select("d", visible, WorkspaceSelectionGesture.RANGE).keys)
        assertEquals(
            WorkspaceBrowserSelection(setOf("d"), "d"),
            selected.select("d", visible - "a", WorkspaceSelectionGesture.RANGE),
        )
    }

    @Test
    fun `select all and refresh only retain visible keys`() {
        val selected = WorkspaceBrowserSelection.all(listOf("a", "b", "c"))
        assertEquals(WorkspaceBrowserSelection(setOf("b", "c"), null), selected.retainVisible(setOf("b", "c", "new")))
        assertEquals(WorkspaceBrowserSelection(), WorkspaceBrowserSelection.all(emptyList()))
    }
}
