/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeConfirmationModal
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalHost
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Exercises the actual focus and modal boundaries for file-row mutation shortcuts. */
class WorkspaceFileRowKeyboardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `modifier clicks select and Enter cannot open a canvas in a multi selection`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val gestures = mutableListOf<WorkspaceSelectionGesture>()
        var opens = 0
        compose.setContent {
            MaterialTheme {
                WorkspaceFileRow(
                    WorkspaceFile("id", "drawing.canvas", "drawing.canvas", CANVAS_MIME_TYPE, 10, "abc", "", ""),
                    workspace,
                    { opens++ },
                    {},
                    ComposeModalRequester {},
                    {},
                    {},
                    selected = true,
                    singleSelection = false,
                    onSelect = { gestures += it },
                    editorAvailable = false,
                )
            }
        }
        val row = compose.onNodeWithText("drawing.canvas")
        row.performMouseInput { click() }
        compose.waitUntil(5_000) { gestures.isNotEmpty() }
        compose.runOnIdle { assertEquals(listOf(WorkspaceSelectionGesture.REPLACE), gestures) }
        for ((key, expected) in listOf(
            Key.CtrlLeft to WorkspaceSelectionGesture.TOGGLE,
            Key.ShiftLeft to WorkspaceSelectionGesture.RANGE,
        )) {
            row.performMultiModalInput {
                key { keyDown(key) }
                mouse {
                    click()
                    advanceEventTime(80)
                    click()
                }
                key { keyUp(key) }
            }
            compose.runOnIdle { assertEquals(expected, gestures.last()) }
        }
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(0, opens) }
    }

    @Test
    fun `selected focused row opens existing rename and exact deletion confirmation`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val requests = mutableListOf<Any>()
        var refreshes = 0
        compose.setContent {
            MaterialTheme {
                WorkspaceFileRow(
                    file("selected"),
                    workspace,
                    {},
                    {},
                    ComposeModalRequester { requests += it },
                    refresh = { refreshes++ },
                    setStatus = {},
                    selected = true,
                )
            }
        }
        val row = compose.onNodeWithText("selected.txt")
        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.assertIsFocused().performKeyInput {
            pressKey(Key.F2)
            pressKey(Key.Delete)
            withKeyDown(Key.MetaLeft) { pressKey(Key.Backspace) }
        }

        // Neither the plain Delete key nor Cmd+Backspace touches the backend before confirmation.
        compose.runOnIdle {
            assertEquals(3, requests.size)
            assertEquals("Rename file", assertIs<ComposeContentModal>(requests[0]).title)
            val delete = assertIs<ComposeConfirmationModal>(requests[1])
            val commandDelete = assertIs<ComposeConfirmationModal>(requests[2])
            assertEquals("Delete workspace file?", delete.title)
            assertEquals(delete.message, commandDelete.message)
            verify(exactly = 0) { workspace.deleteFile(any()) }
            assertEquals(0, refreshes)
            delete.onConfirm()
            verify(exactly = 1) { workspace.deleteFile("selected") }
            assertEquals(1, refreshes)
        }
    }

    @Test
    fun `locked and unselected rows and a focused search field do not receive mutation actions`() {
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val requests = mutableListOf<Any>()
        val requester = ComposeModalRequester { requests += it }
        compose.setContent {
            MaterialTheme {
                Column {
                    OutlinedTextField("search", {}, label = { androidx.compose.material3.Text("Workspace search") })
                    WorkspaceFileRow(file("selected"), workspace, {}, {}, requester, {}, {}, selected = true)
                    WorkspaceFileRow(file("locked"), workspace, {}, {}, requester, {}, {}, locked = true, selected = true)
                    WorkspaceFileRow(file("other"), workspace, {}, {}, requester, {}, {})
                }
            }
        }

        // Send real keystrokes to each control; selection in another row must not capture them.
        for (name in listOf("locked.txt", "other.txt")) {
            val row = compose.onNodeWithText(name)
            row.performSemanticsAction(SemanticsActions.RequestFocus)
            row.assertIsFocused().performKeyInput {
                pressKey(Key.F2)
                pressKey(Key.Delete)
            }
        }
        compose.onNodeWithText("search").performClick().assertIsFocused().performKeyInput {
            pressKey(Key.F2)
            pressKey(Key.Delete)
        }
        compose.runOnIdle {
            assertTrue(requests.isEmpty())
            verify(exactly = 0) { workspace.deleteFile(any()) }
        }
    }

    @Test
    fun `keyboard actions render real dialogs and cancellation leaves the file untouched`() {
        val record = file("original")
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val activeModal = mutableStateOf<ComposeModal?>(null)
        every { workspace.renameFile(record.id, "renamed.txt") } returns
            record.copy(relativePath = "renamed.txt", originalName = "renamed.txt")
        compose.setContent {
            MaterialTheme {
                WorkspaceFileRow(
                    record,
                    workspace,
                    {},
                    {},
                    ComposeModalRequester { activeModal.value = it },
                    refresh = {},
                    setStatus = {},
                    selected = true,
                )
                activeModal.value?.let { modal -> ComposeModalHost(modal, onDismiss = { activeModal.value = null }) }
            }
        }

        // Exercise the real rendered dialog, not the captured onConfirm callback.
        val row = compose.onNodeWithText("original.txt")
        row.performMouseInput { click() }
        // A single click is dispatched after the double-click window for previewable files.
        compose.waitUntil(5_000) { isFocused().matches(row.fetchSemanticsNode()) }
        row.assertIsFocused().performKeyInput { pressKey(Key.Delete) }
        compose.onNodeWithText("Delete workspace file?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { verify(exactly = 0) { workspace.deleteFile(any()) } }

        row.performSemanticsAction(SemanticsActions.RequestFocus)
        row.assertIsFocused().performKeyInput { pressKey(Key.F2) }
        compose.onNodeWithText("Rename file").assertExists()
        compose.onNodeWithText("File name").assertIsFocused().performTextInput("renamed")
        compose.onNodeWithText("Rename", substring = false).performClick()
        compose.runOnIdle { verify(exactly = 1) { workspace.renameFile("original", "renamed.txt") } }
    }

    private fun file(id: String): WorkspaceFile =
        WorkspaceFile(id, "$id.txt", "$id.txt", "text/plain", 10, null, "2026-01-01T00:00:00Z", "2026-01-01T00:00:00Z")
}
