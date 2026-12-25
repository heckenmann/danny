/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableColumn
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTablePort
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Drives the real table panel and modal before allowing a destructive request to reach the port. */
class ComposeTablePanelDeleteTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved =
        WorkspaceTableView(
            "table-1",
            "revision-1",
            WorkspaceTableContent("Plan", listOf(WorkspaceTableColumn("Task", null)), listOf(listOf("Example"))),
        )
    private val state = TablePanelState().apply { open(this@ComposeTablePanelDeleteTest.saved) }
    private val port =
        mockk<WorkspaceTablePort> {
            every { open(saved.id) } answers { saved }
            every { delete(saved.id, saved.revision) } just runs
        }

    @Test
    fun `cancel keeps the table while confirmation removes only the named revision`() {
        render()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Permanently delete \"Plan\" from this workspace?").assertExists()
        // Opening and cancelling the actual dialog must not call the destructive operation.
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete table?").assertDoesNotExist()
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.runOnIdle { assertEquals(saved, state.saved) }

        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete table").performClick()
        compose.waitUntil(5_000) { state.saved == null && state.status == "Table deleted." }
        verify(exactly = 1) { port.delete(saved.id, saved.revision) }
        compose.onNodeWithText("Table deleted.").assertExists()
    }

    @Test
    fun `a newer table revision invalidates the open confirmation`() {
        render()
        compose.onNodeWithText("Delete").performClick()
        val newer = saved.copy(revision = "revision-2", content = saved.content.copy(name = "Updated plan"))
        // Simulate the real refresh path delivering a save while the confirmation remains open.
        compose.runOnIdle { state.refresh(saved, newer) }
        compose.onNodeWithText("Delete table").performClick()
        compose.onNodeWithText("Delete table?").assertDoesNotExist()
        verify(exactly = 0) { port.delete(any(), any()) }
        compose.runOnIdle {
            assertEquals(newer, state.saved)
            state.edit { it.copy(name = "Unsaved") }
        }
        compose.onNodeWithText("Delete").assertIsNotEnabled()
    }

    private fun render() {
        val files = mockk<WorkspaceFilePort> { every { addListener(any()) } returns AutoCloseable {} }
        var modal by mutableStateOf<ComposeModal?>(null)
        val requester = ComposeModalRequester { modal = it }
        compose.setContent {
            MaterialTheme {
                Box {
                    TablePanel(port, files, requester, state)
                    ComposeModalHost(modal) { modal = null }
                }
            }
        }
    }
}
