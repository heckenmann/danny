/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceSyncResult
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/** Exercises the visible error and recovery of a limited automatic metadata scan. */
class ComposeFilesReconciliationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `limited metadata refresh shows sync guidance and recovers after explicit sync`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val synced = AtomicBoolean(false)
        val attempted = CompletionIdlingResource("initial workspace refresh")
        val recovered = CompletionIdlingResource("reconciled workspace refresh")
        every { workspace.listFiles() } answers {
            attempted.complete()
            check(synced.get()) { "Workspace requires synchronization" }
            recovered.complete()
            listOf(WorkspaceFile("f1", "data/notes.txt", "notes.txt", "text/plain", 12, "abc123", "now", "now"))
        }
        every { workspace.listDirectories() } returns listOf("data")
        every { workspace.workspaceRoot() } returns "/tmp/workspace"
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable { }
        every { workspace.addListener(any()) } returns AutoCloseable { }
        every { workspace.syncMetadataWithFilesystem() } answers {
            synced.set(true)
            WorkspaceSyncResult(1, 0, 0, 1)
        }
        composeTestRule.awaitCompletion(attempted) {
            composeTestRule.setContent {
                MaterialTheme {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester { }, mockk(relaxed = true))
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithText("Workspace metadata could not be refreshed. Synchronize the workspace or retry.")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.awaitCompletion(recovered) {
            composeTestRule.onNodeWithContentDescription("Sync workspace files").performClick()
        }
        composeTestRule.onNodeWithText("Folder / · 1 total · 0 visible").assertExists()
    }

    @Test
    fun `retry preserves the stale list and selection until the read refresh succeeds`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val connected = AtomicBoolean(true)
        val resumed = AtomicBoolean(false)
        val changed = slot<() -> Unit>()
        every { workspace.addListener(capture(changed)) } returns AutoCloseable {}
        every { workspace.listFiles() } answers {
            check(connected.get()) { "Workspace connection lost" }
            val original = WorkspaceFile("f1", "notes.txt", "notes.txt", "text/plain", 12, "abc123", "now", "now")
            if (resumed.get()) {
                listOf(original, original.copy(id = "f2", relativePath = "readme.txt", originalName = "readme.txt"))
            } else {
                listOf(original)
            }
        }
        composeTestRule.setContent {
            MaterialTheme {
                FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
            }
        }

        // Trigger the normal metadata notification, then recover with the visible button.
        awaitText("notes.txt")
        composeTestRule.onNodeWithText("notes.txt").performClick().assertIsSelected()
        connected.set(false)
        composeTestRule.runOnIdle { changed.captured() }
        awaitText("Retry refresh")
        composeTestRule.onNodeWithText("notes.txt").assertIsSelected()
        connected.set(true)
        resumed.set(true)
        composeTestRule.onNodeWithText("Retry refresh").performClick()
        awaitText("readme.txt")
        composeTestRule.onNodeWithText("notes.txt").assertIsSelected()
        composeTestRule.onNodeWithText("Retry refresh").assertDoesNotExist()
        verify(exactly = 0) { workspace.syncMetadataWithFilesystem() }
    }

    private fun awaitText(text: String) {
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
