/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Covers blocked download operations and progress refreshes through the Files panel. */
class WorkspaceDownloadControlsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `download controls keep the panel responsive and apply transitions in order`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val initial = WorkspaceDownload("report", "report.bin", WorkspaceDownloadState.DOWNLOADING, 50, 100)
        val downloads = AtomicReference(listOf(initial))
        val loads = CompletionIdlingResource("workspace downloads")
        every { workspace.activeDownloads() } answers {
            loads.complete()
            downloads.get()
        }
        every { workspace.listFiles() } returns emptyList()
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable { }
        every { workspace.addListener(any()) } returns AutoCloseable { }
        composeTestRule.awaitCompletion(loads) {
            composeTestRule.setContent {
                MaterialTheme {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
        }

        checkBlockedControl("Pause download", { workspace.pauseDownload("report") }) {
            downloads.set(listOf(initial.copy(state = WorkspaceDownloadState.PAUSED)))
        }
        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithContentDescription("Resume download").assertExists() }.isSuccess
        }

        checkBlockedControl("Resume download", { workspace.resumeDownload("report") }) { downloads.set(listOf(initial)) }
        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithContentDescription("Pause download").assertExists() }.isSuccess
        }

        checkBlockedControl("Cancel download", { workspace.cancelDownload("report") }) { error("Port unavailable") }
        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithText("Could not cancel download: Port unavailable").assertExists() }.isSuccess
        }

        every { workspace.cancelDownload("report") } answers { downloads.set(emptyList()) }
        composeTestRule.onNodeWithContentDescription("Cancel download").performClick()
        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithText("This folder is empty").assertExists() }.isSuccess
        }
        verify(exactly = 2) { workspace.cancelDownload("report") }
    }

    @Test
    fun `progress events during a blocked refresh request one follow-up snapshot`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val listener = slot<() -> Unit>()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reads = AtomicInteger()
        every { workspace.addDownloadListener(capture(listener)) } returns AutoCloseable { }
        every { workspace.addListener(any()) } returns AutoCloseable { }
        every { workspace.listFiles() } returns emptyList()
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } answers {
            val read = reads.incrementAndGet()
            if (read == 1) {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
            listOf(WorkspaceDownload("report", "report.bin", WorkspaceDownloadState.DOWNLOADING, read.toLong(), 100))
        }
        try {
            composeTestRule.setContent {
                MaterialTheme {
                    FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, mockk(relaxed = true))
                }
            }
            composeTestRule.waitForIdle()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(50) { listener.captured() }
            assertEquals(1, reads.get())
        } finally {
            release.countDown()
        }
        composeTestRule.waitUntil(5_000) {
            runCatching { composeTestRule.onNodeWithText("2 B / 100 B").assertExists() }.isSuccess
        }
        assertEquals(2, reads.get())
        verify(exactly = 1) { workspace.listFiles() }
        verify(exactly = 1) { workspace.listDirectories() }
    }

    @Test
    fun `active transfer replaces existing file actions and preserves selection on completion`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val listener = slot<() -> Unit>()
        val activity = mockk<ActivityPort>(relaxed = true)
        val event = slot<(DownloadActivity) -> Unit>()
        every { activity.addDownloadListener(capture(event)) } returns AutoCloseable {}
        val download = WorkspaceDownload("report", "report.png", WorkspaceDownloadState.DOWNLOADING, 50, 100)
        val file = WorkspaceFile("file-id", "report.png", "report.png", "image/png", 100, "", "", "")
        val downloads = AtomicReference(listOf(download))
        every { workspace.activeDownloads() } answers { downloads.get() }
        every { workspace.listFiles() } returns listOf(file)
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.addDownloadListener(capture(listener)) } returns AutoCloseable { }
        every { workspace.addListener(any()) } returns AutoCloseable { }

        composeTestRule.setContent {
            MaterialTheme {
                FilesPanel(
                    workspace,
                    mockk(relaxed = true),
                    ComposeModalRequester { error("Unexpected preview during transfer") },
                    activity,
                )
            }
        }
        val pendingRow = composeTestRule.onNodeWithText("report.png")
        val fileActions = composeTestRule.onNodeWithContentDescription("File actions for report.png")
        composeTestRule.waitUntil(5_000) { runCatching { pendingRow.assertExists() }.isSuccess }
        fileActions.assertDoesNotExist()
        pendingRow.performClick().assertIsSelected()
        pendingRow.performKeyInput { pressKey(Key.Enter) }
        pendingRow.performMultiModalInput {
            mouse {
                click()
                advanceEventTime(80)
                click()
            }
        }
        composeTestRule.runOnIdle { verify(exactly = 0) { workspace.openFileRead(any()) } }

        event.captured(DownloadActivity(download.id, file.relativePath, DownloadActivityStatus.COMPLETED, 100))
        downloads.set(emptyList())
        listener.captured()
        composeTestRule.waitUntil(5_000) { runCatching { fileActions.assertExists() }.isSuccess }
        composeTestRule.onNodeWithContentDescription("Pause download").assertDoesNotExist()
        composeTestRule.onNodeWithText("report.png").assertIsSelected()
    }

    @Test
    fun `search keeps paused transfers in control of matching destinations in both scopes`() {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val file = WorkspaceFile("id", "report.bin", "invoice.bin", "application/octet-stream", 100, "abcdef123", "", "")
        val paused = WorkspaceDownload("job", file.relativePath, WorkspaceDownloadState.PAUSED, 50, 100)
        val unrelated = paused.copy(id = "other", relativePath = "unrelated.bin")
        every { port.listFiles() } returns listOf(file)
        every { port.listDirectories() } returns emptyList()
        every { port.activeDownloads() } returns listOf(paused, unrelated)
        val dialogs = mutableListOf<Any>()
        composeTestRule.setContent {
            MaterialTheme {
                FilesPanel(port, mockk(relaxed = true), ComposeModalRequester { dialogs += it }, mockk(relaxed = true))
            }
        }
        val row = composeTestRule.onNodeWithText("report.bin")
        composeTestRule.waitUntil(5_000) { runCatching { row.assertExists() }.isSuccess }
        for (recursive in listOf(false, true)) {
            if (recursive) composeTestRule.onNodeWithContentDescription("Search all folders").performClick()
            for (query in listOf(" report ", "INVOICE", "cdef12")) {
                composeTestRule.onNodeWithText("Search files").performTextReplacement(query)
                composeTestRule.onNodeWithText("unrelated.bin").assertDoesNotExist()
                composeTestRule.onNodeWithContentDescription("Resume download").assertExists()
                composeTestRule.onNodeWithContentDescription("File actions for report.bin").assertDoesNotExist()
                row.performClick().performKeyInput {
                    pressKey(Key.F2)
                    pressKey(Key.Delete)
                }
                row.performMultiModalInput { mouse { rightClick() } }
                composeTestRule.onNodeWithText("Rename").assertDoesNotExist()
                composeTestRule.onNodeWithText("Delete").assertDoesNotExist()
                composeTestRule.runOnIdle { assertTrue(dialogs.isEmpty()) }
            }
        }
        verify(exactly = 0) { port.deleteFile(any()) }
    }

    private fun checkBlockedControl(
        description: String,
        call: io.mockk.MockKMatcherScope.() -> Unit,
        complete: () -> Unit,
    ) {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every(call) answers {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS)) { "The panel never completed the responsiveness check." }
            complete()
        }
        try {
            composeTestRule.onNodeWithContentDescription(description).performClick()
            composeTestRule.waitForIdle()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            composeTestRule.onNodeWithContentDescription(description).assertIsNotEnabled()
            composeTestRule.onNodeWithText("Search files").assertExists()
        } finally {
            release.countDown()
        }
        verify(exactly = 1) { call() }
    }
}
