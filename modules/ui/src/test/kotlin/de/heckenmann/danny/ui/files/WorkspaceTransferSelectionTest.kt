/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.DownloadActivity
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/** A transfer can end without producing the requested filename, or without producing a file at all. */
class WorkspaceTransferSelectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val job = WorkspaceDownload("job", "report.bin", WorkspaceDownloadState.DOWNLOADING, 50, 100)
    private val original = WorkspaceFile("old", "report.bin", "report.bin", "application/octet-stream", 42, "", "", "")
    private val workspace = mockk<WorkspaceFilePort>(relaxed = true)
    private val activity = mockk<ActivityPort>(relaxed = true)
    private val listener = slot<() -> Unit>()
    private val event = slot<(DownloadActivity) -> Unit>()
    private val downloads = AtomicReference(listOf(job))
    private val files = AtomicReference(listOf(original))

    private fun selectTransfer() {
        every { workspace.activeDownloads() } answers { downloads.get() }
        every { workspace.listFiles() } answers { files.get() }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.addDownloadListener(capture(listener)) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}
        every { activity.addDownloadListener(capture(event)) } returns AutoCloseable {}
        compose.setContent {
            MaterialTheme { FilesPanel(workspace, mockk(relaxed = true), ComposeModalRequester {}, activity) }
        }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithContentDescription("Pause download").assertExists() }.isSuccess }
        compose.onNodeWithText("report.bin").performClick().assertIsSelected()
    }

    private fun awaitFileActions() {
        compose.waitUntil(
            5_000,
        ) { runCatching { compose.onNodeWithContentDescription("File actions for report.bin").assertExists() }.isSuccess }
        compose.waitForIdle()
        compose.onNodeWithText("report.bin").assertIsNotSelected()
    }

    @Test
    fun `completion of another job does not select a file when this job disappears`() {
        selectTransfer()
        event.captured(DownloadActivity("other", original.relativePath, DownloadActivityStatus.COMPLETED, 42))
        downloads.set(emptyList())
        listener.captured()
        awaitFileActions()
    }

    @Test
    fun `cancelling never selects the unrelated preexisting file`() {
        every { workspace.cancelDownload(job.id) } answers { downloads.set(emptyList()) }
        selectTransfer()
        compose.onNodeWithContentDescription("Cancel download").performClick()
        awaitFileActions()
    }

    @Test
    fun `a completed transfer selects only the server-confirmed destination`() {
        selectTransfer()
        val actual = original.copy(id = "new", relativePath = "report-1.bin", originalName = "report-1.bin", sizeBytes = 100)
        files.set(listOf(original, actual))
        event.captured(DownloadActivity(job.id, actual.relativePath, DownloadActivityStatus.COMPLETED, 100))
        downloads.set(emptyList())
        listener.captured()
        awaitFileActions()
        compose.onNodeWithText("report-1.bin").assertIsSelected()
    }
}
