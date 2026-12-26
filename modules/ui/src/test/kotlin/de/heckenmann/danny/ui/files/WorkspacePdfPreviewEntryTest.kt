/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.PdfViewerPort
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Verifies the file browser passes only its selected managed PDF into the editor preview. */
class WorkspacePdfPreviewEntryTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `preview action opens the selected managed PDF by ID`() {
        val file = WorkspaceFile("pdf-7", "report.pdf", "report.pdf", "application/pdf", 64, "abc123", "now", "now")
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val loaded = CompletionIdlingResource("workspace PDF row")
        every { workspace.listFiles() } answers {
            loaded.complete()
            listOf(file)
        }
        every { workspace.listDirectories() } returns emptyList()
        every { workspace.activeDownloads() } returns emptyList()
        every { workspace.addDownloadListener(any()) } returns AutoCloseable {}
        every { workspace.addListener(any()) } returns AutoCloseable {}
        val modal = mutableStateOf<ComposeContentModal?>(null)
        val requester = ComposeModalRequester { modal.value = it as ComposeContentModal }
        val renderer = mockk<PdfViewerPort>()
        val document = mockk<PdfViewerDocument>(relaxed = true)
        every { document.pages } returns listOf(PdfPageSize(300f, 300f))
        every { document.render(any()) } answers { ByteArray(firstArg<PdfTileRequest>().byteCount) }
        every { renderer.open(file.id) } returns document
        val canvas = mockk<CanvasPort>(relaxed = true)
        val activity = mockk<ActivityPort>(relaxed = true)
        composeTestRule.awaitCompletion(loaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    val current = modal.value
                    if (current == null) {
                        FilesPanel(workspace, canvas, requester, activity, pdfViewer = renderer)
                    } else {
                        current.content { modal.value = null }
                    }
                }
            }
        }

        // Opening the menu alone must not open the managed file or start a renderer.
        composeTestRule.onNodeWithContentDescription("File actions for report.pdf").performClick()
        verify(exactly = 0) { renderer.open(any()) }
        composeTestRule.onNodeWithText("Preview PDF").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodes(hasContentDescription("PDF page 1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.runOnIdle { assertEquals("report.pdf", modal.value?.title) }
        verify(exactly = 1) { renderer.open("pdf-7") }
    }
}
