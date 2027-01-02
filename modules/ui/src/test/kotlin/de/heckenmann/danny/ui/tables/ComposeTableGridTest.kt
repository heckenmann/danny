/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceTableCellPosition
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableView
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the production grid's editable cells and the desktop drag gesture. */
class ComposeTableGridTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `displayed cell text keeps the editor inset when switching columns`() {
        val columns = listOf(WorkspaceTableColumn("A", null), WorkspaceTableColumn("B", null))
        val row = listOf("Artikel", "Anzahl")
        render(WorkspaceTableContent("Plan", columns, listOf(row)))
        val left =
            row.map {
                compose
                    .onAllNodesWithText(it, useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .single { node -> node.boundsInRoot.width > 0f }
                    .boundsInRoot.left
            }
        // The editable text starts eight dp inside WWind's text field, not on its border.
        row.forEachIndexed { column, text ->
            compose.onNodeWithText(text).performMouseInput {
                moveTo(center)
                press()
                release()
            }
            val field = compose.onNodeWithTag("table-cell-editor-0-$column").fetchSemanticsNode().boundsInRoot
            assertEquals(field.left + with(compose.density) { 8.dp.roundToPx() }, left[column], text)
        }
    }

    @Test
    fun `editing a displayed cell changes only that draft cell`() {
        val document = WorkspaceTableContent("Plan", listOf(WorkspaceTableColumn("Task", null)), listOf(listOf("Before")))
        val state = render(document)

        replaceCell("Before", "After", row = 0, column = 0)
        compose.runOnIdle {
            assertEquals(listOf(listOf("After")), state.draft?.rows)
            assertEquals(document, state.saved?.content)
            assertTrue(state.dirty)
        }
    }

    @Test
    fun `sorted and reordered view still edits the correct original row and column`() {
        val document =
            WorkspaceTableContent(
                "Plan",
                listOf(WorkspaceTableColumn("Task", null), WorkspaceTableColumn("Owner", null)),
                listOf(listOf("Zulu", "Bob"), listOf("alpha", "Alice")),
            )
        val state = render(document)
        compose.onAllNodesWithContentDescription("Sort")[0].performClick()
        val task = compose.onNodeWithText("Task")
        val owner = compose.onNodeWithText("Owner")
        assertTrue(top("Alice") < top("Bob"))

        // Hover to expose the actual library drag handle and move Owner before Task.
        owner.performMouseInput { moveTo(center) }
        val handle = compose.onNodeWithContentDescription("Drag column")
        val offset =
            task
                .fetchSemanticsNode()
                .boundsInRoot.center.x - 12f -
                handle
                    .fetchSemanticsNode()
                    .boundsInRoot.center.x
        handle.performMouseInput {
            val origin = center
            moveTo(origin)
            press()
            for (step in 1..16) {
                moveTo(origin + Offset(offset * step / 16, 0f), delayMillis = 20)
            }
            release()
        }
        assertTrue(owner.fetchSemanticsNode().boundsInRoot.left < task.fetchSemanticsNode().boundsInRoot.left)
        compose.runOnIdle { assertEquals(document, state.draft) }

        replaceCell("Alice", "Ada", row = 1, column = 1)
        compose.runOnIdle {
            assertEquals(listOf(listOf("Zulu", "Bob"), listOf("alpha", "Ada")), state.draft?.rows)
        }
        compose.onNodeWithText("Apply column order").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Owner", "Task"), state.draft?.columns?.map { it.name })
            assertEquals(listOf(listOf("Bob", "Zulu"), listOf("Ada", "alpha")), state.draft?.rows)
            assertEquals(document, state.saved?.content)
        }
        compose.onNodeWithText("Apply column order").assertDoesNotExist()
    }

    @Test
    fun `editing the sort key keeps typing attached to that source row`() {
        val document =
            WorkspaceTableContent(
                "Plan",
                listOf(WorkspaceTableColumn("Task", null)),
                listOf(listOf("Zulu"), listOf("alpha")),
            )
        val state = render(document)
        compose.onAllNodesWithContentDescription("Sort")[0].performClick()
        assertTrue(top("alpha") < top("Zulu"))

        // This would move the edited row below Zulu if the view resorted on every keystroke.
        replaceCell("alpha", "zzzz", row = 1, column = 0)
        compose.onNodeWithTag("table-cell-editor-1-0").assertExists()
        compose.runOnIdle {
            assertEquals(listOf(listOf("Zulu"), listOf("zzzz")), state.draft?.rows)
        }
    }

    @Test
    fun `formula cells in ODS workbooks cannot be edited`() {
        val document =
            WorkspaceTableContent(
                "Sheet1",
                listOf(WorkspaceTableColumn("A", null)),
                listOf(listOf("2")),
                WorkspaceTableFormat.ODS,
                listOf(WorkspaceTableCellPosition(0, 0)),
            )
        val state = render(document)

        compose.onNodeWithText("2").performMouseInput {
            moveTo(center)
            press()
            release()
        }

        compose.onNodeWithTag("table-cell-editor-0-0").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(document, state.draft)
        }
    }

    @Test
    fun `literal cells in ODS workbooks can be edited in the draft`() {
        val document =
            WorkspaceTableContent(
                "Budget",
                listOf(WorkspaceTableColumn("Item", null)),
                listOf(listOf("Before")),
                WorkspaceTableFormat.ODS,
            )
        val state = render(document)

        replaceCell("Before", "After", row = 0, column = 0)
        compose.runOnIdle {
            assertEquals(listOf(listOf("After")), state.draft?.rows)
            assertEquals(document, state.saved?.content)
            assertTrue(state.dirty)
        }
    }

    @Test
    fun `remove uses the selected sorted row and keeps remaining columns aligned`() {
        val document =
            WorkspaceTableContent(
                "Plan",
                listOf(WorkspaceTableColumn("Task", null), WorkspaceTableColumn("Owner", null)),
                listOf(listOf("Zulu", "Bob"), listOf("alpha", "Alice")),
            )
        val state = render(document)
        compose.onAllNodesWithContentDescription("Sort")[0].performClick()
        assertTrue(top("Alice") < top("Bob"))
        compose.onNodeWithText("Alice").performMouseInput {
            moveTo(center)
            press()
            release()
        }
        // Display row 1 is the second saved row.
        compose.onNodeWithText("Remove row 1").performClick()
        compose.onNodeWithText("Remove column").performClick()
        compose.onNodeWithText("Remove column 1: Task").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Owner"), state.draft?.columns?.map { it.name })
            assertEquals(listOf(listOf("Bob")), state.draft?.rows)
            assertEquals(document, state.saved?.content)
        }
    }

    private fun render(document: WorkspaceTableContent): TablePanelState {
        val state = TablePanelState()
        state.open(WorkspaceTableView("table", "revision", document))
        compose.setContent {
            MaterialTheme {
                key(state.gridSession) {
                    TableGrid(
                        draft = checkNotNull(state.draft),
                        enabled = true,
                        onCell = { row, column, value ->
                            state.edit { draft ->
                                val rows = draft.rows.toMutableList()
                                rows[row] = rows[row].toMutableList().apply { set(column, value) }
                                draft.copy(rows = rows)
                            }
                        },
                        onColumn = { _, _ -> error("The header should not be edited") },
                        onApplyColumnOrder = state::applyColumnOrder,
                        onRemoveRow = state::removeRow,
                        onRemoveColumn = state::removeColumn,
                        structureEditable = document.format != WorkspaceTableFormat.ODS,
                    )
                }
            }
        }
        return state
    }

    private fun top(value: String) =
        compose
            .onNodeWithText(value)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun replaceCell(
        previous: String,
        value: String,
        row: Int,
        column: Int,
    ) {
        compose.onNodeWithText(previous).performMouseInput {
            moveTo(center)
            press()
            release()
        }
        val editor = compose.onNodeWithTag("table-cell-editor-$row-$column")
        editor.performTextClearance()
        editor.performTextInput(value)
    }
}
