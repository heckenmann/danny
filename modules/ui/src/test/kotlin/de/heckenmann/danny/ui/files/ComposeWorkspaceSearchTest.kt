/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Searches a workspace snapshot from the same controls used by the desktop UI. */
class ComposeWorkspaceSearchTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `hiding dot paths updates folder rows and recursive search without a rescan`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val modal = mutableStateOf<ComposeModal?>(null)
        every { workspace.listFiles() } returns listOf(file(".note.txt"), file(".archive/note.txt"), file("note.txt"))
        every { workspace.listDirectories() } returns listOf(".archive")
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(920.dp, 740.dp)) {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester { modal.value = it }, mockk(relaxed = true))
                    modal.value?.let { active -> ComposeModalHost(active, onDismiss = { modal.value = null }) }
                }
            }
        }

        awaitText(".note.txt")
        compose.onNodeWithText(".archive").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter workspace file metadata").performClick()
        compose.onNodeWithText("Show dot-prefixed files and folders").performClick()
        compose.onNodeWithText("Apply filters").performClick()

        compose.onNodeWithText(".archive").assertDoesNotExist()
        compose.onNodeWithText(".note.txt").assertDoesNotExist()
        compose.onNodeWithContentDescription("Search all folders").performClick()
        compose.onNodeWithText("Search files").performTextReplacement("note")
        compose.onNodeWithText("note.txt").assertIsDisplayed()
        compose.onNodeWithText(".archive/note.txt").assertDoesNotExist()
        verify(exactly = 1) { workspace.listFiles() }
    }

    @Test
    fun `recursive search displays unambiguous paths without leaving the current folder`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        every { workspace.listFiles() } returns
            listOf(file("a/readme.txt"), file("b/nested/readme.txt"), file("b/report.pdf"))
        every { workspace.activeDownloads() } returns
            listOf(
                WorkspaceDownload("pending", "b/readme-new.txt", WorkspaceDownloadState.DOWNLOADING, 10, 100),
                WorkspaceDownload("unrelated", "b/movie.mp4", WorkspaceDownloadState.PAUSED, 20, 100),
            )
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(920.dp, 740.dp)) {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
        }

        // From folder a, the default search sees only that folder's file.
        awaitText("0 files")
        compose.onNodeWithContentDescription("Open folder a").performClick()
        compose.onNodeWithText("Search files").performTextReplacement("readme")
        compose.onNodeWithText("readme.txt").assertIsDisplayed()
        compose.onNodeWithText("b/nested/readme.txt").assertDoesNotExist()

        // Across folders, identical basenames are distinct and only matching pending transfers appear.
        compose.onNodeWithContentDescription("Search all folders").performClick().assertIsSelected()
        compose.onNodeWithText("a/readme.txt").assertIsDisplayed()
        compose.onNodeWithText("b/nested/readme.txt").assertIsDisplayed()
        compose.onNodeWithText("b/readme-new.txt").assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("b/readme-new.txt").fetchSemanticsNodes().size)
        compose.onNodeWithText("b/movie.mp4").assertDoesNotExist()
        compose.onNodeWithText("b/report.pdf").assertDoesNotExist()

        compose.onNodeWithText("Search files").performTextReplacement("unmatched")
        compose.onNodeWithText("No matching files").assertIsDisplayed()
        compose.onNodeWithText("Search files").performTextReplacement("")
        compose.onNodeWithText("1 file").assertIsDisplayed()
        compose.onNodeWithText("readme.txt").assertIsDisplayed()
        verify(exactly = 1) { workspace.listFiles() }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun file(path: String): WorkspaceFile =
        WorkspaceFile(path, path, path.substringAfterLast('/'), "text/plain", 10, "digest", "now", "now")
}
