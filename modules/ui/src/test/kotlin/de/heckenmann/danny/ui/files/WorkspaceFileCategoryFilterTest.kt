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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Verifies that category filtering operates on the visible workspace listing. */
class WorkspaceFileCategoryFilterTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `category uses normalized MIME and preserves files with pending content metadata`() {
        val categories =
            listOf(
                "images" to "IMAGE/SVG+XML; charset=utf-8",
                "documents" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "text" to "application/manifest+json",
                "archives" to "application/x-7z-compressed",
                "audio" to "audio/mpeg",
                "video" to "video/mp4",
                CANVAS_FILE_TYPE to CANVAS_MIME_TYPE,
                OTHER_FILE_TYPE to "application/octet-stream",
            )
        val pending = file("pending", "application/octet-stream").copy(sha256 = null)
        val files = categories.map { (id, mime) -> file(id, mime) } + pending

        // Pending entries remain visible but the text query still applies to them.
        categories.forEach { (id, _) ->
            assertEquals(listOf(id, "pending"), filterWorkspaceFiles(files, "", id).map { it.id })
        }
        assertEquals(emptyList(), filterWorkspaceFiles(files, "unrelated", "images"))
    }

    @Test
    fun `files panel dropdown switches listings without requesting another workspace scan`() {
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
        composeTestRule.onNodeWithText("All files").performClick()
        composeTestRule.onNodeWithText("Images").performClick()
        composeTestRule.onNodeWithText("picture.png").assertIsDisplayed()
        composeTestRule.onNodeWithText("report.pdf").assertDoesNotExist()
        composeTestRule.onNodeWithText("Images").performClick()
        composeTestRule.onNodeWithText("Documents").performClick()
        composeTestRule.onNodeWithText("report.pdf").assertIsDisplayed()
        composeTestRule.onNodeWithText("picture.png").assertDoesNotExist()
        verify(exactly = 1) { workspace.listFiles() }
    }

    private fun file(
        name: String,
        mime: String,
    ): WorkspaceFile = WorkspaceFile(name, name, name, mime, 1, "digest", "2026-01-01T00:00:00Z", "2026-01-01T00:00:00Z")
}
