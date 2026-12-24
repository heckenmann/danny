/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSelectionAction
import de.heckenmann.danny.protocol.CanvasSelectionOperation
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

class CanvasCompactSelectionActionsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `compact canvas exposes selection arrangement actions`() {
        val figures =
            listOf(
                CanvasFigureSnapshot(0, "rectangle", 10.0, 10.0, 30.0, 20.0, id = "first"),
                CanvasFigureSnapshot(1, "rectangle", 80.0, 20.0, 40.0, 30.0, id = "second"),
            )
        val snapshot = CanvasSnapshot(0, 100, true, figures = figures, selectedFigureIndices = setOf(0, 1))
        val canvas = mockk<CanvasPort>(relaxed = true)
        every { canvas.snapshot() } returns snapshot
        every { canvas.applyEdit(any()) } returns snapshot

        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(280.dp, 400.dp)) {
                    CanvasPanel(
                        canvas,
                        mockk<WorkspaceFilePort>(relaxed = true),
                        ComposeModalRequester { },
                        mockk<ActivityPort>(relaxed = true),
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Align and distribute selected figures").performClick()
        composeTestRule.onNodeWithText("Align left").performClick()
        // The canvas dispatches edits asynchronously; wait for the real command to reach the port.
        verify(exactly = 1, timeout = 5_000) {
            canvas.applyEdit(
                match {
                    it.selectionOperation == CanvasSelectionOperation(CanvasSelectionAction.ALIGN_LEFT)
                },
            )
        }
    }
}
