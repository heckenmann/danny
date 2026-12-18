/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasChangeActor
import de.heckenmann.danny.protocol.CanvasChangeRecord
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CanvasDocumentCodecTest {
    @Test
    fun `change history round trips and rejects cross document records`() {
        val snapshot = CanvasSnapshot(1, 100, true, figures = listOf(CanvasFigureSnapshot(0, "rectangle", 0.0, 0.0, 20.0, 10.0)))
        val figureId = snapshot.figures.single().id
        val change = CanvasChangeRecord(snapshot.documentId, 1, 1, CanvasChangeActor.MODEL, "drawRect", listOf(figureId), listOf(figureId))

        val document = CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(snapshot, listOf(change)))

        assertEquals(listOf(change), document.changes)
        assertFailsWith<IllegalArgumentException> {
            CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(snapshot, listOf(change.copy(documentId = "other"))))
        }
    }

    @Test
    fun `encode and decode round trip preserves figures and view state`() {
        val figures =
            listOf(
                CanvasFigureSnapshot(
                    index = 0,
                    type = "text",
                    x = 10.0,
                    y = 20.0,
                    width = 80.0,
                    height = 24.0,
                    content = "Hi",
                    color = "#fff",
                    displayName = "Greeting",
                ),
                CanvasFigureSnapshot(index = 1, type = "rectangle", x = 0.0, y = 0.0, width = 50.0, height = 50.0, color = "#000"),
            )
        val snapshot =
            CanvasSnapshot(figureCount = 2, zoomPercent = 150, gridVisible = false, selectedFigureIndices = setOf(1), figures = figures)

        val text = CanvasDocumentCodec.encode(snapshot)
        val document = CanvasDocumentCodec.decode(text)

        assertEquals(CanvasDocumentCodec.VERSION, document.version)
        assertEquals(150, document.zoomPercent)
        assertEquals(false, document.gridVisible)
        assertEquals(2, document.figures.size)
        assertEquals(listOf(0, 1), document.figures.map { it.index })
        assertEquals("Hi", document.figures[0].content)
        assertEquals("Greeting", document.figures[0].displayName)
        assertEquals(snapshot.documentId, document.documentId)
        assertEquals(figures.map { it.id }, document.figures.map { it.id })
    }

    @Test
    fun `legacy documents receive repeatable document-scoped figure IDs`() {
        val legacy =
            """{"version":2,"zoomPercent":100,"gridVisible":true,"figures":[{"index":8,"type":"rectangle","x":1.0,"y":2.0,"width":30.0,"height":40.0}]}"""

        val first = CanvasDocumentCodec.decode(legacy)
        val reopened = CanvasDocumentCodec.decode(legacy)

        assertEquals(first.documentId, reopened.documentId)
        assertEquals(first.figures.map { it.id }, reopened.figures.map { it.id })
        assertEquals("legacy-canvas:0", first.figures.single().id)
    }

    @Test
    fun `decode reindexes figures in document order`() {
        val figures =
            listOf(
                CanvasFigureSnapshot(index = 99, type = "circle", x = 5.0, y = 5.0, width = 10.0, height = 10.0),
                CanvasFigureSnapshot(index = 42, type = "line", x = 1.0, y = 1.0, width = 5.0, height = 5.0),
            )
        val snapshot = CanvasSnapshot(figureCount = 2, zoomPercent = 100, gridVisible = true, figures = figures)

        val document = CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(snapshot))

        assertEquals(listOf(0, 1), document.figures.map { it.index })
    }

    @Test
    fun `decode rejects duplicate stable figure IDs`() {
        val json =
            """
            {
                "version": ${CanvasDocumentCodec.VERSION},
                "documentId": "doc-1",
                "zoomPercent": 100,
                "gridVisible": true,
                "figures": [
                    {"id":"figure-1","index":0,"type":"rectangle","x":0,"y":0,"width":10,"height":10},
                    {"id":"figure-1","index":1,"type":"rectangle","x":20,"y":0,"width":10,"height":10}
                ]
            }
            """.trimIndent()

        assertFailsWith<IllegalArgumentException> { CanvasDocumentCodec.decode(json) }
    }

    @Test
    fun `decode rejects unsupported versions`() {
        val json =
            """
            {
                "version": 999,
                "zoomPercent": 100,
                "gridVisible": true,
                "figures": []
            }
            """.trimIndent()

        assertFailsWith<IllegalArgumentException> {
            CanvasDocumentCodec.decode(json)
        }
    }

    @Test
    fun `decode tolerates unknown fields`() {
        val json =
            """
            {
                "version": ${CanvasDocumentCodec.VERSION},
                "zoomPercent": 100,
                "gridVisible": true,
                "figures": [],
                "futureField": true
            }
            """.trimIndent()

        val document = CanvasDocumentCodec.decode(json)
        assertEquals(emptyList(), document.figures)
    }
}
