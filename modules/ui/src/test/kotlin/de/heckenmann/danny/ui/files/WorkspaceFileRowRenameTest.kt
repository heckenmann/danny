/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test

/** Verifies that relative-path display does not change the filename used by rename. */
class WorkspaceFileRowRenameTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `rename dialog uses basename when row displays relative path`() {
        val file = WorkspaceFile("nested", "projects/demo/notes.txt", "notes.txt", "text/plain", 12, "abc", "now", "now")
        var modal: ComposeContentModal? = null
        composeTestRule.setContent {
            MaterialTheme {
                WorkspaceFileRow(
                    file,
                    mockk<WorkspaceFilePort>(relaxed = true),
                    {},
                    {},
                    ComposeModalRequester { modal = it as? ComposeContentModal },
                    {},
                    {},
                    showRelativePath = true,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("File actions for ${file.relativePath}").performClick()
        composeTestRule.onNodeWithText("Rename workspace file").performClick()

        val renameModal = requireNotNull(modal)
        composeTestRule.setContent { MaterialTheme { renameModal.content {} } }
        composeTestRule.onNodeWithText("notes.txt").assertIsDisplayed()
    }
}
