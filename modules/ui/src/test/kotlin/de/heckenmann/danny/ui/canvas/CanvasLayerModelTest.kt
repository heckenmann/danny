/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CanvasLayerModelTest {
    @Test
    fun `layers are frontmost first with meaningful names and mind maps grouped`() {
        val snapshot =
            CanvasSnapshot(
                revision = 2,
                figureCount = 4,
                zoomPercent = 100,
                gridVisible = true,
                figures =
                    listOf(
                        CanvasFigureSnapshot(0, "rectangle", 0.0, 0.0, 20.0, 20.0, id = "back"),
                        CanvasFigureSnapshot(
                            1,
                            "rectangle",
                            0.0,
                            0.0,
                            20.0,
                            20.0,
                            content = "Root",
                            mindMapId = "map-1",
                            mindMapRole = "node-card",
                            id = "card",
                        ),
                        CanvasFigureSnapshot(
                            2,
                            "line",
                            0.0,
                            0.0,
                            20.0,
                            20.0,
                            mindMapId = "map-1",
                            mindMapRole = "connector",
                            id = "connector",
                        ),
                        CanvasFigureSnapshot(3, "text", 0.0, 0.0, 20.0, 20.0, content = "Title", id = "front"),
                    ),
            )

        val layers = snapshot.canvasLayers()

        assertEquals(listOf("figure:front", "mind-map:map-1", "figure:back"), layers.map(CanvasLayerRow::id))
        assertEquals("Text", layers.first().label)
        assertEquals("Mind map · Root", layers[1].label)
        assertEquals(listOf("card", "connector"), layers[1].figureIds)
    }

    @Test
    fun `custom names override the type fallback`() {
        val unnamed = CanvasFigureSnapshot(0, "text", 0.0, 0.0, 20.0, 20.0, content = "Drawn text", id = "unnamed")
        val named = unnamed.copy(displayName = "  Header  ")

        assertEquals("Text", unnamed.layerLabel())
        assertEquals("Header", named.layerLabel())
    }

    @Test
    fun `grouped figures appear as one layer row in draw order`() {
        val snapshot =
            CanvasSnapshot(
                revision = 2,
                figureCount = 3,
                zoomPercent = 100,
                gridVisible = true,
                figures =
                    listOf(
                        CanvasFigureSnapshot(0, "rectangle", 0.0, 0.0, 20.0, 20.0, id = "first", groupId = "group-1"),
                        CanvasFigureSnapshot(1, "text", 30.0, 0.0, 20.0, 20.0, id = "middle"),
                        CanvasFigureSnapshot(2, "circle", 60.0, 0.0, 20.0, 20.0, id = "second", groupId = "group-1"),
                    ),
            )

        val rows = snapshot.canvasLayers()

        assertEquals(listOf("group:group-1", "figure:middle"), rows.map(CanvasLayerRow::id))
        assertEquals(listOf("first", "second"), rows.first().figureIds)
        assertEquals("Group · 2 layers", rows.first().label)
    }

    @Test
    fun `drag preview changes order and resolves a stable insertion anchor`() {
        val layers =
            listOf("front", "middle", "back").mapIndexed { index, id ->
                CanvasLayerRow(id, listOf(id), "rectangle", id, 2 - index)
            }
        val preview = layers.move(2, 0)

        assertEquals(listOf("back", "front", "middle"), preview.map(CanvasLayerRow::id))
        assertEquals("front", preview.beforeFigureId("back", setOf("back")))
        assertEquals(null, preview.beforeFigureId("middle", setOf("middle")))
        assertNotEquals(layers, preview)
        assertEquals(preview, preview.move(0, 0))
    }

    @Test
    fun `drag preview keeps multiple selected layers together in their relative order`() {
        val layers =
            listOf("front", "middle", "back").mapIndexed { index, id ->
                CanvasLayerRow(id, listOf(id), "rectangle", id, 2 - index)
            }

        assertEquals(layers, layers.moveSelection(0, 1, setOf("front", "middle")))
        assertEquals(
            listOf("middle", "front", "back"),
            layers.moveSelection(0, 1, setOf("front", "back")).map(CanvasLayerRow::id),
        )
    }
}
