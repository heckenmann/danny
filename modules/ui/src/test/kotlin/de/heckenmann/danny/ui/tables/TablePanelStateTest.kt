/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers the open-table and local-draft rules independently of window rendering. */
class TablePanelStateTest {
    @Test
    fun `external removal clears clean views and detaches dirty drafts only for the observed selection`() {
        val state = TablePanelState()
        val first = view("first", "r1", "First")
        val second = view("second", "r2", "Second")
        state.open(first)
        state.removedExternally(first)
        assertEquals(null, state.draft)
        state.open(second)
        state.removedExternally(first)
        assertEquals(second, state.saved)
        state.edit { it.copy(name = "Local") }
        state.removedExternally(second)
        assertEquals(null, state.saved)
        assertEquals("Local", state.draft?.name)
        assertTrue(state.dirty)
    }

    @Test
    fun `clean open table follows remote edits without changing another table`() {
        val state = TablePanelState()
        val opened = view("first", "r1", "Original")
        state.open(opened)

        state.refresh(opened, view("second", "r2", "Other"))
        assertEquals(opened, state.saved)
        val changed = view("first", "r2", "New")
        state.refresh(opened, changed)
        assertEquals(changed.content, state.draft)
        assertFalse(state.dirty)
    }

    @Test
    fun `new ODS draft starts with a small editable worksheet grid`() {
        val state = TablePanelState()

        state.newTable(WorkspaceTableFormat.ODS)

        assertEquals(WorkspaceTableFormat.ODS, state.draft?.format)
        assertEquals(2, state.draft?.columns?.size)
        assertEquals(listOf(listOf("", ""), listOf("", "")), state.draft?.rows)
        assertTrue(state.dirty)
    }

    @Test
    fun `dirty draft survives a model edit and outdated refresh`() {
        val state = TablePanelState()
        val opened = view("first", "r1", "Original")
        state.open(opened)
        state.edit { it.copy(name = "Local draft") }

        state.refresh(opened, view("first", "r2", "Model edit"))
        assertTrue(state.remoteChange)
        assertEquals("Local draft", state.draft?.name)
        assertEquals("r1", state.saved?.revision)

        state.newTable()
        state.refresh(opened, view("first", "r2", "Model edit"))
        assertEquals("Untitled table", state.draft?.name)
        assertFalse(state.remoteChange)
    }

    @Test
    fun `invalid permutations and stale reorder actions keep the current draft unchanged`() {
        val state = TablePanelState()
        val document =
            WorkspaceTableContent(
                "Plan",
                listOf(WorkspaceTableColumn("A", null), WorkspaceTableColumn("B", null)),
                listOf(listOf("1", "2")),
            )
        state.open(WorkspaceTableView("table", "rev", document))
        state.applyColumnOrder(document, listOf(0, 0))
        assertEquals(document, state.draft)

        // A gesture queued before another edit must not replace the newer draft.
        state.edit { it.copy(name = "New name") }
        val newer = state.draft
        state.applyColumnOrder(document, listOf(1, 0))
        assertEquals(newer, state.draft)
    }

    @Test
    fun `last column cannot be removed while it still contains rows`() {
        val state = TablePanelState()
        val document = WorkspaceTableContent("Plan", listOf(WorkspaceTableColumn("Task", null)), listOf(listOf("Keep")))
        state.open(WorkspaceTableView("table", "rev", document))
        state.removeColumn(document, 0)
        assertEquals(document, state.draft)

        // Remove the row explicitly before removing the empty final column.
        state.removeRow(document, 0)
        val empty = checkNotNull(state.draft)
        state.removeColumn(empty, 0)
        assertEquals(empty.copy(columns = emptyList()), state.draft)
        assertEquals(document, state.saved?.content)
    }

    @Test
    fun `a deletion result clears only the matching saved table and preserves a draft`() {
        val state = TablePanelState()
        val first = view("first", "r1", "First")
        val current = view("second", "r2", "Second")
        state.open(current)
        // A delayed result cannot close another table or discard newer unsaved work.
        state.clearDeleted(first)
        assertEquals(current, state.saved)
        state.edit { it.copy(name = "Draft") }
        state.clearDeleted(current)
        assertEquals("Draft", state.draft?.name)
        state.open(current)
        state.clearDeleted(current)
        assertEquals(null, state.saved)
        assertEquals(null, state.draft)
    }

    private fun view(
        id: String,
        revision: String,
        name: String,
    ) = WorkspaceTableView(id, revision, WorkspaceTableContent(name, emptyList(), emptyList()))
}
