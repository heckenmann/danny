/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import io.ak1.drawbox.domain.model.Mode
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasInlineTextEditorTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `save commits multiline text against the revision and stable figure id`() {
        val snapshot = snapshot()
        val request = snapshot.textEditRequest()
        val edits = mutableListOf<CanvasEdit>()
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                CanvasSurface(
                    snapshot = snapshot,
                    workspace = mockk<WorkspaceFilePort>(),
                    mode = Mode.SELECT,
                    editable = true,
                    onEdit = edits::add,
                    onStroke = { _, _, _ -> },
                    modifier =
                        androidx.compose.ui.Modifier
                            .size(480.dp, 320.dp),
                    textEditRequest = request,
                    onFinishTextEdit = { dismissed = true },
                )
            }
        }

        compose.onNodeWithTag("Canvas inline text editor").performTextReplacement("New label\nsecond line")
        compose.onNodeWithText("Save").performClick()

        assertEquals(1, edits.size)
        assertEquals(4L, edits.single().revision)
        assertEquals("doc-1", edits.single().documentId)
        assertEquals(setOf("text-1"), edits.single().selectionIds)
        assertEquals(
            "New label\nsecond line",
            edits
                .single()
                .textChanges
                .single()
                .text,
        )
        assertTrue(dismissed)
    }

    @Test
    fun `F2 opens the inline editor for the selected text figure`() {
        val snapshot = snapshot()
        var target: String? = null
        compose.setContent {
            MaterialTheme {
                CanvasSurface(
                    snapshot = snapshot,
                    workspace = mockk<WorkspaceFilePort>(),
                    mode = Mode.SELECT,
                    editable = true,
                    onEdit = {},
                    onStroke = { _, _, _ -> },
                    modifier =
                        androidx.compose.ui.Modifier
                            .size(480.dp, 320.dp),
                    onStartTextEdit = { target = it },
                )
            }
        }

        val canvas = compose.onNodeWithTag("DrawBox canvas")
        canvas.performClick()
        canvas.performKeyInput { pressKey(Key.F2) }

        assertEquals("text-1", target)
    }

    @Test
    fun `escape cancels and stale canvas revision disables saving`() {
        val state = mutableStateOf(snapshot())
        val request = state.value.textEditRequest()
        var editCount = 0
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                CanvasSurface(
                    snapshot = state.value,
                    workspace = mockk<WorkspaceFilePort>(),
                    mode = Mode.SELECT,
                    editable = true,
                    onEdit = { editCount++ },
                    onStroke = { _, _, _ -> },
                    modifier =
                        androidx.compose.ui.Modifier
                            .size(480.dp, 320.dp),
                    textEditRequest = request,
                    onFinishTextEdit = { dismissed = true },
                )
            }
        }

        compose.onNodeWithTag("Canvas inline text editor").performKeyInput { pressKey(Key.Escape) }
        assertTrue(dismissed)
        assertEquals(0, editCount)

        dismissed = false
        state.value = state.value.copy(revision = 5)
        compose.waitForIdle()
        compose.onNodeWithText("Canvas changed. Cancel and reopen the editor to avoid overwriting newer text.").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    private fun snapshot(): CanvasSnapshot {
        val text = CanvasFigureSnapshot(0, "text", 20.0, 30.0, 120.0, 24.0, id = "text-1", content = "Old label", rotation = 22.0)
        return CanvasSnapshot(
            figureCount = 1,
            zoomPercent = 100,
            gridVisible = true,
            selectedFigureIndices = setOf(0),
            figures = listOf(text),
            revision = 4,
            documentId = "doc-1",
        )
    }

    private fun CanvasSnapshot.textEditRequest(): CanvasTextEditRequest {
        val figure = figures.single()
        return CanvasTextEditRequest(figure.id, revision, documentId, figure.content)
    }
}
