/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

/** Verifies that search filters the visible workspace listing without requesting another scan. */
class WorkspaceBrowserSearchPresentationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `files panel searches mixed types without requesting another workspace scan`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        every { workspace.listFiles() } returns listOf(file("picture.png", "image/png"), file("report.pdf", "application/pdf"))

        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(900.dp, 700.dp)) {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithText("report.pdf").assertExists() }.isSuccess
        }
        composeTestRule.onNodeWithText("Type").assertDoesNotExist()
        composeTestRule.onNodeWithText("picture.png").assertIsDisplayed()
        composeTestRule.onNodeWithText("report.pdf").assertIsDisplayed()
        composeTestRule.onNodeWithText("Search files").performTextReplacement("report")
        composeTestRule.onNodeWithText("report.pdf").assertIsDisplayed()
        composeTestRule.onNodeWithText("picture.png").assertDoesNotExist()
        verify(exactly = 1) { workspace.listFiles() }
    }

    private fun file(
        name: String,
        mime: String,
    ): WorkspaceFile = WorkspaceFile(name, name, name, mime, 1, "digest", "2026-01-01T00:00:00Z", "2026-01-01T00:00:00Z")
}
