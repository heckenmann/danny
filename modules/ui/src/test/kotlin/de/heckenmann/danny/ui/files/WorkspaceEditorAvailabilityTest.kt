/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.rightClick
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals

/** Both menus must observe the same bounded content check, including a replacement at a stable ID. */
class WorkspaceEditorAvailabilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the actions menu rechecks a text file after it becomes binary`() = checkRevision(false)

    @Test
    fun `the context menu rechecks a text file after it becomes binary`() = checkRevision(true)

    private fun checkRevision(context: Boolean) {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        val file = WorkspaceFile("note", "note.txt", "note.txt", "text/plain", 1, "a".repeat(64), "", "")
        val current = mutableStateOf(file)
        val invalid = AtomicBoolean()
        val rejected = AtomicBoolean()
        val opened = mutableListOf<ComposeModal>()
        every { port.readEditorText(file.id) } answers {
            if (invalid.get()) {
                rejected.set(true)
                throw IllegalArgumentException("NOT_EDITABLE_TEXT: file contains NUL characters")
            }
            WorkspaceEditorText(WorkspaceTextEditorFormat.PLAIN_TEXT, "a", file.sha256)
        }
        compose.setContent {
            MaterialTheme {
                val files = listOf(current.value)
                WorkspaceFileResults(
                    listing = WorkspaceBrowserListing(emptyList(), files),
                    visibleFiles = files,
                    currentDirectory = "",
                    downloads = emptyList(),
                    crossFolderSearch = false,
                    downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                    sort = WorkspaceBrowserSort(),
                    workspaceFileService = port,
                    modalRequester = ComposeModalRequester { opened += it },
                    refresh = {},
                    setStatus = {},
                    onOpenDirectory = {},
                    onOpenCanvas = {},
                    onImportSvg = {},
                    onSaveAs = null,
                )
            }
        }

        fun openMenu() {
            if (context) {
                compose.onNodeWithText("note.txt").performMultiModalInput { mouse { rightClick() } }
            } else {
                compose.onNodeWithContentDescription("File actions for note.txt").performClick()
            }
            compose.onNodeWithText(if (context) "Rename" else "Rename workspace file").assertExists()
        }
        openMenu()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Open in text editor").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Open in text editor").performClick()
        compose.runOnIdle {
            assertEquals(1, opened.size)
            invalid.set(true)
            current.value = file.copy(sha256 = "b".repeat(64))
        }
        openMenu()
        compose.onNodeWithText("Open in text editor").assertDoesNotExist()
        compose.waitUntil(5_000) { rejected.get() }
        compose.onNodeWithText("Open in text editor").assertDoesNotExist()
    }
}
