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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceEditorText
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Check the real two menus and default actions without launching an external program. */
class WorkspaceActivationTest {
    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val fileTypes =
        mapOf(
            "a.png" to "image/png",
            "b.pdf" to "application/octet-stream",
            "c.txt" to "text/plain",
            "d.canvas" to CANVAS_MIME_TYPE,
        )
    private val files = fileTypes.map { (name, type) -> WorkspaceFile(name, name, name, type, 42, null, "", "") }

    private fun render(downloads: List<WorkspaceDownload> = emptyList()) {
        val port = mockk<WorkspaceFilePort>(relaxed = true)
        every { port.readEditorText("c.txt") } returns WorkspaceEditorText(WorkspaceTextEditorFormat.PLAIN_TEXT, "Valid", null)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(680.dp, 540.dp)) {
                    WorkspaceFileResults(
                        listing = WorkspaceBrowserListing(emptyList(), files),
                        visibleFiles = files,
                        currentDirectory = "",
                        downloads = downloads,
                        crossFolderSearch = false,
                        downloadControls = WorkspaceDownloadControls({ true }, { _, _, _ -> }),
                        sort = WorkspaceBrowserSort(),
                        workspaceFileService = port,
                        modalRequester = ComposeModalRequester { opened += "c.txt" },
                        refresh = {},
                        setStatus = {},
                        onOpenDirectory = {},
                        onOpenCanvas = { opened += it.id },
                        onImportSvg = {},
                        onSaveAs = null,
                        onPreviewPdf = { opened += it.id },
                        onPreviewImage = { opened += it.id },
                        onOpenWith = { error("External launch was not requested") },
                    )
                }
            }
        }
    }

    @Test
    fun `enter and double click choose the same in-app action for each supported row`() {
        render()
        for (name in fileTypes.keys) {
            val row = compose.onNodeWithText(name)
            row.performClick()
            compose.mainClock.advanceTimeBy(600)
            row.assertIsSelected()
            compose.runOnIdle { assertTrue(opened.isEmpty()) }
            row.performKeyInput { pressKey(Key.Enter) }
            compose.runOnIdle { assertEquals(listOf(name), opened.toList()) }
            row.performMultiModalInput {
                mouse {
                    advanceEventTime(600)
                    click()
                    advanceEventTime(90)
                    click()
                }
            }
            compose.runOnIdle {
                assertEquals(listOf(name, name), opened.toList())
                opened.clear()
            }
        }
    }

    @Test
    fun `a PDF with an unchecked type has both explicit preview actions`() {
        render()
        compose.onNodeWithContentDescription("File actions for b.pdf").performClick()
        compose.onNodeWithText("Preview PDF").performClick()
        compose.onNodeWithText("b.pdf").performMultiModalInput { mouse { rightClick() } }
        compose.onNodeWithText("Preview PDF").performClick()
        compose.runOnIdle { assertEquals(listOf("b.pdf", "b.pdf"), opened.toList()) }
    }

    @Test
    fun `an unfinished download and modified clicks never open a document`() {
        render(listOf(WorkspaceDownload("job", "b.pdf", WorkspaceDownloadState.PAUSED, 4, 42)))
        compose.onNodeWithText("b.pdf").performClick().performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithContentDescription("File actions for b.pdf").assertDoesNotExist()
        val image = compose.onNodeWithText("a.png")
        image.performMultiModalInput {
            key { keyDown(Key.CtrlLeft) }
            mouse {
                click()
                advanceEventTime(90)
                click()
            }
            key { keyUp(Key.CtrlLeft) }
        }
        compose.mainClock.advanceTimeBy(600)
        val button = compose.onNodeWithContentDescription("File actions for a.png")
        button.performSemanticsAction(SemanticsActions.RequestFocus)
        button.performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Preview image").assertExists()
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
    }
}
