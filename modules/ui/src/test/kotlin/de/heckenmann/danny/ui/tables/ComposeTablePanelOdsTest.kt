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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTableContent
import de.heckenmann.danny.protocol.WorkspaceTableFormat
import de.heckenmann.danny.protocol.WorkspaceTableView
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Exercises native ODS creation through the real Tables panel toolbar and save action. */
class ComposeTablePanelOdsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `new OpenDocument spreadsheet can be saved through the Tables panel`() {
        val state = TablePanelState()
        val port =
            mockk<de.heckenmann.danny.protocol.WorkspaceTablePort> {
                every { list(any()) } returns
                    de.heckenmann.danny.protocol
                        .WorkspaceTablePage(emptyList(), null)
                every { save(null, null, any()) } answers {
                    WorkspaceTableView("ods-1", "revision-1", thirdArg<WorkspaceTableContent>())
                }
            }
        val files = mockk<WorkspaceFilePort> { every { addListener(any()) } returns AutoCloseable {} }
        var modal by mutableStateOf<ComposeModal?>(null)

        compose.setContent {
            MaterialTheme {
                Box {
                    TablePanel(port, files, ComposeModalRequester { modal = it }, state)
                    ComposeModalHost(modal) { modal = null }
                }
            }
        }

        compose.onNodeWithText("New").performClick()
        compose.onNodeWithText("OpenDocument spreadsheet").performClick()
        compose.onNodeWithText("Worksheet name (read-only)").assertExists()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { state.saved != null && !state.dirty }

        compose.runOnIdle { assertEquals(WorkspaceTableFormat.ODS, state.saved?.content?.format) }
        verify(exactly = 1) {
            port.save(
                null,
                null,
                match { it.format == WorkspaceTableFormat.ODS },
            )
        }
    }
}
