/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test

/** Exercises the actual workspace action menu and read-only metadata dialog. */
class WorkspaceFilePropertiesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `file properties show safe display metadata without requesting the content`() {
        val privateSource = "/hidden/source/note.txt"
        val file = WorkspaceFile("fixture", "reports/note.txt", privateSource, "text/plain", 723, "a".repeat(64), "now", "now")
        // No service methods are stubbed: a content read or mutation would fail this smoke test.
        val workspace = mockk<WorkspaceFilePort>()
        compose.setContent {
            MaterialTheme {
                var modal by remember { mutableStateOf<ComposeModal?>(null) }
                WorkspaceFileRow(file, workspace, {}, {}, ComposeModalRequester { modal = it }, {}, {})
                ComposeModalHost(modal, onDismiss = { modal = null })
            }
        }
        // Use the real three-dot menu; the stored source name must never be shown.
        compose.onNodeWithContentDescription("File actions for note.txt").performClick()
        compose.onNodeWithText("File properties").performClick()
        compose.onNodeWithText("Name").assertExists()
        compose.onAllNodesWithText("text/plain").assertCountEquals(2)
        compose.onAllNodesWithText("723 B").assertCountEquals(2)
        compose.onNodeWithText("Last updated").assertExists()
        compose.onNodeWithText(privateSource, substring = true).assertDoesNotExist()
        compose.onNodeWithText("a".repeat(64), substring = true).assertDoesNotExist()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("File properties").assertDoesNotExist()
    }
}
