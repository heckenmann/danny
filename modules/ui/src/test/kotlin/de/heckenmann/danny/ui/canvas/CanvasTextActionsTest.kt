/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CanvasTextActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `edit entry point accepts one text figure and mind map label only`() {
        val text = CanvasFigureSnapshot(0, "text", 0.0, 0.0, 80.0, 24.0, content = "Hello")
        val mapCard = text.copy(type = "rectangle", id = "card-1", mindMapId = "map-1", mindMapNodeId = "node-1", mindMapRole = "node-card")
        val mapLabel = text.copy(type = "text", mindMapId = "map-1", mindMapNodeId = "node-1", mindMapRole = "node-label")
        val shape = text.copy(type = "rectangle")

        assertEquals(text, snapshot(text).selectedTextFigure())
        assertEquals(mapLabel, snapshot(mapLabel).selectedTextFigure())
        assertEquals(mapLabel.copy(index = 1), snapshot(mapCard, mapLabel).selectedTextFigure())
        assertNull(snapshot(shape).selectedTextFigure())
        assertNull(snapshot(text, shape).selectedTextFigure())
    }

    @Test
    fun `accessible toolbar action starts editing the selected text figure`() {
        val figure = CanvasFigureSnapshot(0, "text", 0.0, 0.0, 80.0, 24.0, content = "Hello")
        var target: CanvasFigureSnapshot? = null
        compose.setContent {
            MaterialTheme {
                CanvasTextActions(snapshot(figure), editable = true, onBeginEdit = { target = it })
            }
        }

        compose.onNodeWithContentDescription("Edit selected text").performClick()

        assertEquals(figure, target)
    }

    @Test
    fun `inline editor stays inside the canvas viewport vertically`() {
        assertEquals(180, clampedCanvasEditorY(260, editorHeight = 120, viewportHeight = 300))
        assertEquals(0, clampedCanvasEditorY(260, editorHeight = 360, viewportHeight = 300))
    }

    private fun snapshot(vararg figures: CanvasFigureSnapshot) =
        CanvasSnapshot(
            figureCount = figures.size,
            zoomPercent = 100,
            gridVisible = true,
            selectedFigureIndices = figures.indices.toSet(),
            figures = figures.mapIndexed { index, figure -> figure.copy(index = index) },
        )
}
