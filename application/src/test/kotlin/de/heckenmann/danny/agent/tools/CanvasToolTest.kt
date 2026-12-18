/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolCanvasImage
import de.heckenmann.danny.agent.tools.api.ToolCanvasPreview
import de.heckenmann.danny.agent.tools.api.ToolCanvasRegion
import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import de.heckenmann.danny.model.CanvasMindMapAction
import de.heckenmann.danny.model.ModelContinuationMediaCollector
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasToolTest {
    @Test
    fun `vision inspection attaches bounded preview only to transient continuation`() {
        val port = mockk<CanvasToolPort>()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3)
        val region = ToolCanvasRegion(10.0, 20.0, 120.0, 80.0)
        every { port.inspectPreview(12L, region) } returns
            ToolCanvasPreview(ToolCanvasImage("png", "image/png", png, 120, 80), 12, region)
        val collector = ModelContinuationMediaCollector()
        val tool = CanvasTool(port)

        val result =
            tool.execute(
                """{"action":"inspect","revision":12,"region":{"x":10,"y":20,"width":120,"height":80}}""",
                mapOf(
                    ModelContinuationMediaCollector.VISION_SUPPORTED_CONTEXT_KEY to true,
                    ModelContinuationMediaCollector.CONTEXT_KEY to collector,
                ),
            )
        val response = Json.parseToJsonElement(result.content).jsonObject
        val media = collector.take().single()

        assertTrue(result.success)
        assertEquals("true", response["previewAttachedToNextModelStep"]!!.jsonPrimitive.content)
        assertEquals(12, response["revision"]!!.jsonPrimitive.content.toInt())
        assertEquals(1.0, response["renderScale"]!!.jsonPrimitive.content.toDouble())
        assertTrue(response["renderWarnings"]!!.jsonArray.isEmpty())
        assertEquals(png.toList(), media.bytes.toList())
        assertTrue(result.content.length < 300)
        verify(exactly = 0) { port.saveCapture(any(), any(), any()) }
    }

    @Test
    fun `text only inspection returns bounded geometry without rendering or storing an image`() {
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns
            """{"revision":4,"documentId":"doc","figures":[{"id":"shape","type":"rectangle","x":10,"y":12,"width":30,"height":20,"points":[1,2]}]}"""

        val result = CanvasTool(port).execute("""{"action":"inspect","revision":4}""")
        val response = Json.parseToJsonElement(result.content).jsonObject
        val figure = response["figures"]!!.jsonArray.single().jsonObject

        assertTrue(result.success)
        assertEquals("false", response["visionInputSupported"]!!.jsonPrimitive.content)
        assertEquals("shape", figure["id"]!!.jsonPrimitive.content)
        assertEquals(false, "points" in figure)
        verify(exactly = 0) { port.inspectPreview(any(), any()) }
        verify(exactly = 0) { port.saveCapture(any(), any(), any()) }
    }

    @Test
    fun `get returns current canvas snapshot`() {
        val tool = newCanvasTool()

        val result = tool.execute("""{"action":"get"}""")
        val content = Json.parseToJsonElement(result.content).jsonObject

        assertTrue(result.success)
        assertEquals("0", content["figureCount"]!!.jsonPrimitive.content)
    }

    @Test
    fun `canvas tool exposes frontmost layers and revision checked style edits`() {
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns
            """{"revision":8,"documentId":"doc-1","figures":[{"id":"shape-1","index":0,"type":"rectangle","content":""},{"id":"label-1","index":1,"type":"text","content":"Label"},{"id":"image-1","index":2,"type":"image","content":"","displayName":"Backdrop"}]}"""
        var editJson: String? = null
        every { port.applyEdit(any()) } answers {
            editJson = firstArg()
            "{}"
        }
        val tool = CanvasTool(port)

        val layers = Json.parseToJsonElement(tool.execute("""{"action":"getLayers"}""").content).jsonObject
        assertEquals(
            "image-1",
            layers["layers"]!!
                .jsonArray
                .first()
                .jsonObject["id"]!!
                .jsonPrimitive.content,
        )
        assertEquals(
            "Backdrop",
            layers["layers"]!!
                .jsonArray
                .first()
                .jsonObject["displayName"]!!
                .jsonPrimitive.content,
        )

        val result =
            tool.execute(
                """{"action":"setStyle","revision":8,"documentId":"doc-1","selectionIds":["shape-1","image-1"],"color":"#AABBCC","strokeColor":"#112233"}""",
            )

        assertTrue(result.success)
        verify(exactly = 1) { port.applyEdit(any()) }
        val edit = Json.parseToJsonElement(requireNotNull(editJson)).jsonObject
        val style = edit["styleChanges"]!!.jsonArray.single().jsonObject
        assertEquals("8", edit["revision"]!!.jsonPrimitive.content)
        assertEquals("doc-1", edit["documentId"]!!.jsonPrimitive.content)
        assertEquals(setOf("shape-1", "image-1"), edit["selectionIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals("#AABBCC", style["color"]!!.jsonPrimitive.content)
        assertEquals("#112233", style["strokeColor"]!!.jsonPrimitive.content)
        assertEquals("true", style["updateStrokeColor"]!!.jsonPrimitive.content)
        val response = Json.parseToJsonElement(result.content).jsonObject
        assertEquals(
            "image-1",
            response["skippedIds"]!!
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
    }

    @Test
    fun `canvas tool moves stable selected layers before a current layer anchor`() {
        val port = mockk<CanvasToolPort>()
        var editJson: String? = null
        every { port.applyEdit(any()) } answers {
            editJson = firstArg()
            "{}"
        }
        val tool = CanvasTool(port)

        val result =
            tool.execute(
                """{"action":"moveLayers","revision":17,"documentId":"doc-2","selectionIds":["shape-1","shape-2"],"beforeFigureId":"shape-3"}""",
            )

        assertTrue(result.success)
        val edit = Json.parseToJsonElement(requireNotNull(editJson)).jsonObject
        assertEquals("17", edit["revision"]!!.jsonPrimitive.content)
        assertEquals("doc-2", edit["documentId"]!!.jsonPrimitive.content)
        assertEquals(setOf("shape-1", "shape-2"), edit["selectionIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals("shape-3", edit["layerMove"]!!.jsonObject["beforeFigureId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `canvas tool renames a layer by stable figure ID`() {
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns
            """{"revision":8,"documentId":"doc-1","figures":[{"id":"shape-1","index":0,"type":"rectangle","content":""}]}"""
        var editJson: String? = null
        every { port.applyEdit(any()) } answers {
            editJson = firstArg()
            "{}"
        }
        val tool = CanvasTool(port)

        val named =
            tool.execute(
                """{"action":"setLayerName","revision":8,"documentId":"doc-1","figureId":"shape-1","displayName":"Header"}""",
            )
        assertTrue(named.success)
        val edit = Json.parseToJsonElement(requireNotNull(editJson)).jsonObject
        val change = edit["nameChanges"]!!.jsonArray.single().jsonObject
        assertEquals("shape-1", change["figureId"]!!.jsonPrimitive.content)
        assertEquals("Header", change["displayName"]!!.jsonPrimitive.content)
    }

    @Test
    fun `draw actions delegate to canvas operations`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        tool.execute("""{"action":"drawText","text":"Hello","x":1,"y":2}""")
        tool.execute("""{"action":"drawLine","x1":1,"y1":2,"x2":3,"y2":4}""")
        tool.execute("""{"action":"drawCircle","centerX":8,"centerY":9,"radius":3}""")
        val result = tool.execute("""{"action":"drawRect","x":10,"y":20,"width":100,"height":50,"fillColor":"#ff0000"}""")
        val content = Json.parseToJsonElement(result.content).jsonObject

        assertTrue(result.success)
        assertEquals(listOf("drawText", "drawLine", "drawCircle", "drawRect"), canvas.actions)
        assertEquals("1", content["figureCount"]!!.jsonPrimitive.content)
    }

    @Test
    fun `one nested mind map tool action delegates the complete tree`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        val result =
            tool.execute(
                """{"action":"createMindMap","root":{"text":"Plan","children":[{"text":"Build","children":[{"text":"Test"}]}]}}""",
            )

        assertTrue(result.success)
        assertEquals(listOf("mindMap:CREATE"), canvas.actions)
        assertEquals("Plan", canvas.lastMindMapCommand?.root?.text)
        assertEquals(
            "Build",
            canvas.lastMindMapCommand
                ?.root
                ?.children
                ?.single()
                ?.text,
        )
        assertEquals(
            "Test",
            canvas.lastMindMapCommand
                ?.root
                ?.children
                ?.single()
                ?.children
                ?.single()
                ?.text,
        )
        assertEquals(CanvasMindMapAction.CREATE, canvas.lastMindMapCommand?.action)
    }

    @Test
    fun `drawStroke action delegates to canvas operations`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        val result =
            tool.execute(
                """{"action":"drawStroke","points":[{"x":0,"y":0},{"x":10,"y":5},{"x":20,"y":12}],"color":"#ff00ff","width":3.0}""",
            )

        assertTrue(result.success)
        assertEquals(listOf("drawStroke"), canvas.actions)
        val figure = canvas.lastFigure
        assertEquals("stroke", figure.type)
        assertEquals("#ff00ff", figure.color)
        assertEquals(3.0, figure.strokeWidth)
        assertEquals(3, figure.points.size)
    }

    @Test
    fun `importSvg creates a complete drawing through one canvas action`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        val result = tool.execute("""{"action":"importSvg","svg":"<svg viewBox=\"0 0 20 20\"><rect width=\"10\" height=\"8\"/></svg>"}""")

        assertTrue(result.success)
        assertEquals(listOf("importFigures:1"), canvas.actions)
        assertEquals("rect", canvas.lastFigure.type)
    }

    @Test
    fun `drawStroke rejects fewer than two points`() {
        val tool = newCanvasTool()

        val result = tool.execute("""{"action":"drawStroke","points":[{"x":0,"y":0}]}""")

        assertEquals(false, result.success)
        assertTrue(result.error.orEmpty().contains("points"))
    }

    @Test
    fun `selection mutation actions delegate to canvas operations`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        tool.execute("""{"action":"drawRect","x":10,"y":20,"width":100,"height":50}""")
        val selected = tool.execute("""{"action":"selectAt","x":15,"y":25}""")
        tool.execute("""{"action":"moveFigure","index":0,"deltaX":5,"deltaY":6}""")
        tool.execute("""{"action":"resizeFigure","index":0,"width":80,"height":40}""")
        val deleted = tool.execute("""{"action":"deleteSelectedFigures"}""")

        assertTrue(selected.success)
        assertTrue(deleted.success)
        assertEquals(
            listOf("drawRect", "selectAt", "moveFigure", "resizeFigure", "deleteSelectedFigures"),
            canvas.actions,
        )
    }

    @Test
    fun `select with index still works and select with indices supports multi-selection`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        tool.execute("""{"action":"select","index":2}""")
        tool.execute("""{"action":"select","indices":[1,3,5]}""")

        assertEquals(listOf("select:[2]", "select:[1, 3, 5]"), canvas.actions)
    }

    @Test
    fun `save and open document actions delegate to canvas operations`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        val saved = tool.execute("""{"action":"saveDocument","name":"diagram"}""")
        val opened = tool.execute("""{"action":"openDocument","id":"canvas-1"}""")

        assertTrue(saved.success)
        assertTrue(opened.success)
        assertEquals(listOf("saveDocument:diagram", "openDocument:canvas-1:null"), canvas.actions)
        assertTrue(saved.content.contains("canvas/diagram.canvas"))
    }

    @Test
    fun `clear and unsupported actions return deterministic results`() {
        val canvas = FakeCanvasOperations()
        val tool = CanvasTool(CanvasToolPortAdapter(canvas, FakeConversationStore(), mockk<WorkspaceFileService>(relaxed = true)))

        tool.execute("""{"action":"drawText","text":"Hello","x":1,"y":2}""")
        val clear = tool.execute("""{"action":"clear"}""")
        val unsupported = tool.execute("""{"action":"unknown"}""")

        assertTrue(clear.success)
        val clearContent = Json.parseToJsonElement(clear.content).jsonObject
        assertEquals("0", clearContent["figureCount"]!!.jsonPrimitive.content)
        assertEquals(false, unsupported.success)
        assertEquals("Unsupported canvas action", unsupported.error)
    }

    private fun newCanvasTool(canvas: FakeCanvasOperations = FakeCanvasOperations()): CanvasTool =
        CanvasTool(
            CanvasToolPortAdapter(
                canvas,
                FakeConversationStore(),
                mockk<WorkspaceFileService>(relaxed = true),
            ),
        )
}
