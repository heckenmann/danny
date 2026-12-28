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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.assertTrue

class WorkspaceFilePanelStateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `initial workspace load keeps row geometry with skeletons`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { workspace.listFiles() } answers {
            loading.countDown()
            check(release.await(5, SECONDS))
            emptyList()
        }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}

        try {
            compose.setContent {
                MaterialTheme {
                    FilesPanel(workspace, mockk<CanvasPort>(relaxed = true), ComposeModalRequester {}, mockk<ActivityPort>(relaxed = true))
                }
            }
            assertTrue(loading.await(5, SECONDS))
            compose.onNodeWithTag("workspace-loading-row-0").assertExists()
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `empty folder and empty search have different results`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("empty workspace files")
        every { workspace.listFiles() } answers {
            loaded.complete()
            emptyList()
        }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}
        compose.awaitCompletion(loaded) {
            compose.setContent {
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

        compose.onNodeWithText("This folder is empty").assertExists()
        compose.onNodeWithText("Search files").performTextInput("missing")
        compose.onNodeWithText("No matching files").assertExists()
    }

    @Test
    fun `short narrow file browser exposes search and folder rows independently`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("compact workspace files")
        every { workspace.listFiles() } answers {
            loaded.complete()
            sampleFiles()
        }
        every { workspace.listDirectories() } returns listOf("data")
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}
        compose.awaitCompletion(loaded) {
            compose.setContent {
                MaterialTheme {
                    Box(Modifier.size(208.dp, 250.dp)) {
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

        compose.onNodeWithContentDescription("File browser controls scrollbar").assertIsDisplayed()
        compose.onNodeWithText("Search files").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Search all folders").assertIsDisplayed()
        compose
            .onNodeWithText("data")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithContentDescription("Open folder data").performClick()
        compose.onNodeWithText("notes.txt", substring = true).performScrollTo().assertIsDisplayed()
    }

    private fun sampleFiles() =
        listOf(
            WorkspaceFile("f1", "data/notes.txt", "notes.txt", "text/plain", 12, "abc123", "now", "now"),
            WorkspaceFile("f2", "data/diagram.canvas", "diagram.canvas", CANVAS_MIME_TYPE, 256, "def456", "now", "now"),
        )
}
