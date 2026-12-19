/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.CanvasStackingAction
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class CanvasStyleActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `palette applies a preset only to selected editable figures`() {
        val rectangle = CanvasFigureSnapshot(0, "rectangle", 0.0, 0.0, 100.0, 80.0, id = "rect-1", color = "#FF0000")
        val image = CanvasFigureSnapshot(1, "image", 10.0, 10.0, 20.0, 20.0, id = "image-1")
        var changedIds = emptyList<String>()
        var changedColor: String? = null
        val snapshot = CanvasSnapshot(2, 100, true, selectedFigureIndices = setOf(0, 1), figures = listOf(rectangle, image))

        compose.setContent {
            MaterialTheme {
                Row {
                    CanvasStyleActions(snapshot, true, { ids, color ->
                        changedIds = ids
                        changedColor = color
                    }, { _, _ -> }, {})
                }
            }
        }

        compose.onNodeWithContentDescription("Canvas colors").assertIsEnabled().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Canvas colors").assertIsSelected()
        compose.onNodeWithText("No fill").assertExists()
        compose.onNodeWithContentDescription("Use color #1D4ED8", useUnmergedTree = true).performClick()

        compose.runOnIdle {
            assertEquals(listOf("rect-1"), changedIds)
            assertEquals("#1D4ED8", changedColor)
        }
    }

    @Test
    fun `arrange menu disables stacking commands at the order boundary`() {
        val figure = CanvasFigureSnapshot(0, "rectangle", 0.0, 0.0, 100.0, 80.0, id = "rect-1")
        val snapshot = CanvasSnapshot(1, 100, true, selectedFigureIndices = setOf(0), figures = listOf(figure))
        var stacked: CanvasStackingAction? = null

        compose.setContent {
            MaterialTheme {
                Row { CanvasStyleActions(snapshot, true, { _, _ -> }, { _, _ -> }, { action -> stacked = action }) }
            }
        }

        compose.onNodeWithContentDescription("Arrange selected figures").performClick()
        compose.onNodeWithText("Bring to Front").assertIsNotEnabled()
        compose.onNodeWithText("Send to Back").assertIsNotEnabled()
        compose.onNodeWithText("Bring Forward").assertIsNotEnabled()
        compose.onNodeWithText("Send Backward").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(null, stacked) }
    }
}
