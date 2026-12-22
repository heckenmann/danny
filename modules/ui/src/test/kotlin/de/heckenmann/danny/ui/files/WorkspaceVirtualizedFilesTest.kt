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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

/** Checks that large real panel listings are lazily composed and do not request the host's workspace path. */
class WorkspaceVirtualizedFilesTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `a long folder exposes distant rows only after scrolling to them`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("long workspace listing")
        every { workspace.listFiles() } answers {
            loaded.complete()
            List(200) { index ->
                val name = "file${index + 1}.txt"
                WorkspaceFile("id-$index", name, name, "text/plain", 123, "sha", "now", "now")
            }
        }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}

        composeTestRule.awaitCompletion(loaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    Box(Modifier.size(480.dp, 420.dp)) {
                        FilesPanel(
                            workspace,
                            mockk<CanvasPort>(relaxed = true),
                            ComposeModalRequester {},
                            mockk<ActivityPort>(relaxed = true),
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("file1.txt").assertIsDisplayed()
        composeTestRule.onNodeWithText("file200.txt").assertDoesNotExist()
        composeTestRule.onNodeWithTag("workspace-file-results").performScrollToIndex(199)
        composeTestRule
            .onNodeWithText("file200.txt")
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        composeTestRule.onNodeWithContentDescription("Sort workspace files").performClick()
        composeTestRule.onNodeWithText("Name, ascending").performClick()
        composeTestRule.onNodeWithTag("workspace-file-results").performScrollToIndex(0)
        composeTestRule.onNodeWithText("file200.txt").assertIsDisplayed()
        composeTestRule.onNodeWithText("file1.txt").assertDoesNotExist()
        verify(exactly = 0) { workspace.workspaceRoot() }
    }
}
