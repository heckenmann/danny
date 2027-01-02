/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import de.heckenmann.danny.protocol.WorkspaceEditorSaveResult
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Exercises the actual workspace row, Compose modal, and explicit conflict and discard controls. */
class WorkspaceTextEditorModalTest {
    @get:Rule
    val compose = createComposeRule()

    private val first = WorkspaceEditorText(WorkspaceTextEditorFormat.PLAIN_TEXT, "initial", "a".repeat(64))
    private val newer = first.copy(text = "external", revision = "b".repeat(64))
    private val file = WorkspaceFile("id", "note.txt", "note.txt", "text/plain", 7, "a".repeat(64), "now", "now")
    private val files = mockk<WorkspaceFilePort>()
    private var saved: WorkspaceFile? = null

    @Test
    fun `opens read only and confirms saving against the newly observed revision`() {
        val updated = file.copy(sha256 = "c".repeat(64), sizeBytes = 5)
        every { files.readEditorText(file.id) } returnsMany listOf(first, first, newer)
        every { files.saveEditorText(file.id, "draft", first.revision!!) } returns WorkspaceEditorSaveResult.Conflict
        every { files.saveEditorText(file.id, "draft", newer.revision!!) } returns WorkspaceEditorSaveResult.Saved(updated)
        showRow()
        open()
        awaitText("initial")
        compose.onNodeWithText("Save").assertDoesNotExist()
        editToDraft()
        compose.onNodeWithText("Save").performClick()
        awaitText("Overwrite disk version")
        verify(exactly = 0) { files.saveEditorText(file.id, "draft", newer.revision!!) }
        compose.onNodeWithText("Overwrite disk version").performClick()
        awaitText("draft")
        compose.runOnIdle { assertEquals(updated, saved) }
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `discarding an unsaved draft requires an explicit confirmation`() {
        every { files.readEditorText(file.id) } returns first
        showRow()
        open()
        awaitText("initial")
        editToDraft()
        val frame = compose.onNodeWithTag("Internal modal")
        val before = frame.getUnclippedBoundsInRoot()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard your unsaved changes?").assertExists()
        assertEquals(before, frame.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Keep editing").performClick()
        assertEquals(before, frame.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        // Cancel ends editing without dismissing the file reader.
        compose.onNodeWithText("initial").assertExists()
        compose.onNodeWithText("Edit").assertIsEnabled()
        verify(exactly = 0) { files.saveEditorText(any(), any(), any()) }
    }

    @Test
    fun `header close must ask before dismissing a dirty editor`() {
        every { files.readEditorText(file.id) } returns first
        showRow()
        open()
        awaitText("initial")
        editToDraft()
        val frame = compose.onNodeWithTag("Internal modal")
        val before = frame.getUnclippedBoundsInRoot()
        compose.onNodeWithText("Close").assertIsEnabled().performClick()
        compose.onNodeWithText("Discard your unsaved changes?").assertExists()
        assertEquals(before, frame.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Keep editing").performClick()
        assertEquals(before, frame.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        compose.onNodeWithText("Workspace text editor").assertDoesNotExist()
        verify(exactly = 0) { files.saveEditorText(any(), any(), any()) }
    }

    @Test
    fun `a bounded preview does not expose edit or save`() {
        every { files.readEditorText(file.id) } returns first.copy(revision = null)
        showRow()
        open()
        awaitText("This file is large. Showing a read-only preview.")
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `binary content named txt has no editor action`() {
        val checked =
            java.util.concurrent.atomic
                .AtomicBoolean()
        every { files.readEditorText(file.id) } answers {
            checked.set(true)
            throw IllegalArgumentException("NOT_EDITABLE_TEXT")
        }
        showRow(file.copy(mimeType = "application/octet-stream"))
        compose.waitUntil(5000) { checked.get() }
        compose.onNodeWithContentDescription("File actions for note.txt").performClick()
        compose.onNodeWithText("Open in text editor").assertDoesNotExist()
    }

    @Test
    fun `generic metadata can still offer a bounded read only preview`() {
        every { files.readEditorText(file.id) } returns first.copy(revision = null)
        showRow(file.copy(mimeType = "application/octet-stream"))
        compose.onNodeWithContentDescription("File actions for note.txt").performClick()
        awaitText("Open in text editor")
    }

    private fun showRow(displayed: WorkspaceFile = file) {
        var modal by mutableStateOf<ComposeModal?>(null)
        compose.setContent {
            MaterialTheme {
                WorkspaceFileRow(
                    file = displayed,
                    workspaceFileService = files,
                    openCanvas = {},
                    importSvg = {},
                    modalRequester = ComposeModalRequester { modal = it },
                    refresh = { saved = file.copy(sha256 = "c".repeat(64), sizeBytes = 5) },
                    setStatus = {},
                )
                ComposeModalHost(modal, onDismiss = { modal = null })
            }
        }
    }

    private fun open() {
        // Exercise the file browser entry point, not just the editor modal.
        compose.onNodeWithContentDescription("File actions for ${file.originalName}").performClick()
        awaitText("Open in text editor")
        compose.onNodeWithText("Open in text editor").performClick()
    }

    private fun editToDraft() {
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("File contents").assertIsFocused().performTextClearance()
        compose.onNodeWithContentDescription("File contents").performTextInput("draft")
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }
}
