package de.heckenmann.visualagent.agent.tools

import de.heckenmann.visualagent.agent.tools.api.ToolResult
import de.heckenmann.visualagent.agent.tools.canvas.CanvasToolMutationResult
import de.heckenmann.visualagent.agent.tools.canvas.CanvasToolQuery
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CanvasToolQueryTest {
    @Test
    fun `summary pages are deterministic and cursors reject a changed revision`() {
        val source = snapshot((0..2).map(::figure), revision = 7)
        val first = CanvasToolQuery.query(source, input("""{"detail":"summary","limit":2}"""))
        val firstPage = Json.parseToJsonElement(first.content).jsonObject
        val cursor = firstPage["query"]!!.jsonObject["nextCursor"]!!.jsonPrimitive.content
        val second = CanvasToolQuery.query(source, input("""{"detail":"summary","limit":2,"cursor":"$cursor"}"""))
        val secondPage = Json.parseToJsonElement(second.content).jsonObject

        assertEquals(listOf("f0", "f1"), ids(firstPage))
        assertEquals(listOf("f2"), ids(secondPage))
        assertFalse(first.content.contains("points"))
        assertTrue(
            firstPage["query"]!!
                .jsonObject["truncated"]!!
                .jsonPrimitive.content
                .toBoolean(),
        )
        assertThrows(IllegalArgumentException::class.java) {
            CanvasToolQuery.query(
                snapshot((0..2).map(::figure), revision = 8),
                input("""{"detail":"summary","limit":2,"cursor":"$cursor"}"""),
            )
        }
    }

    @Test
    fun `filters return empty pages and selected fields stay selective`() {
        val source = snapshot((0..2).map(::figure))
        val empty = CanvasToolQuery.query(source, input("""{"detail":"summary","ids":["missing"]}"""))
        val selected = CanvasToolQuery.query(source, input("""{"detail":"selected","fields":["color"],"ids":["f1"]}"""))
        val selectionOnly = CanvasToolQuery.query(source, input("""{"detail":"summary","selectionOnly":true}"""))
        val region = CanvasToolQuery.query(source, input("""{"detail":"summary","filterBounds":{"x":205,"y":0,"width":1,"height":1}}"""))
        val longText =
            CanvasToolQuery.query(
                snapshot(listOf(figure(0).replace("label-0", "x".repeat(3_000)))),
                input("""{"detail":"summary"}"""),
            )
        val selectedFigure =
            Json
                .parseToJsonElement(selected.content)
                .jsonObject["figures"]!!
                .jsonArray
                .single()
                .jsonObject

        assertEquals(emptyList<String>(), ids(Json.parseToJsonElement(empty.content).jsonObject))
        assertEquals(setOf("id", "index", "color"), selectedFigure.keys)
        assertEquals(listOf("f1"), ids(Json.parseToJsonElement(selectionOnly.content).jsonObject))
        assertEquals(listOf("f2"), ids(Json.parseToJsonElement(region.content).jsonObject))
        val longTextPage = Json.parseToJsonElement(longText.content).jsonObject
        assertEquals(
            160,
            longTextPage["figures"]!!
                .jsonArray
                .single()
                .jsonObject["content"]!!
                .jsonPrimitive.content.length,
        )
        assertTrue(
            longTextPage["query"]!!
                .jsonObject["truncated"]!!
                .jsonPrimitive.content
                .toBoolean(),
        )
    }

    @Test
    fun `long strokes and mutation summaries remain bounded and identify changed geometry`() {
        val points = (0..5_000).joinToString(",") { "{\"x\":$it,\"y\":0}" }
        val before =
            """{"documentId":"doc","revision":4,"figureCount":2,"selectedFigureIndices":[],"figures":[""" +
                """{"id":"stroke","index":0,"type":"stroke","x":0,"y":0,"width":5000,"height":1,"points":[$points]},""" +
                """{"id":"stable","index":1,"type":"rectangle","x":100,"y":100,"width":10,"height":10}]}"""
        val after = before.replace("\"revision\":4", "\"revision\":5").replace("\"x\":100,\"y\":100", "\"x\":120,\"y\":130")
        val source = Json.parseToJsonElement(before).jsonObject
        val result = CanvasToolQuery.query(source, input("""{"detail":"summary","ids":["stroke"]}"""))
        val full = CanvasToolQuery.query(source, input("""{"detail":"full","ids":["stroke"]}"""))
        val compact = CanvasToolMutationResult.compact(before, after, ToolResult("canvas", true, """{"warnings":["partial"]}"""))
        val compactObject = Json.parseToJsonElement(compact.content).jsonObject
        val fullFigure =
            Json
                .parseToJsonElement(full.content)
                .jsonObject["figures"]!!
                .jsonArray
                .single()
                .jsonObject

        assertTrue(result.content.length < before.length / 20)
        assertTrue(full.content.length <= 28_000)
        assertEquals(256, fullFigure["points"]!!.jsonArray.size)
        assertTrue(fullFigure["pointsTruncated"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(compact.content.length < before.length / 20)
        assertEquals(listOf("stable"), compactObject["changedIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(
            "partial",
            compactObject["warnings"]!!
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        assertEquals(
            100.0,
            compactObject["affectedBounds"]!!
                .jsonObject["x"]!!
                .jsonPrimitive.content
                .toDouble(),
        )
        assertEquals(
            30.0,
            compactObject["affectedBounds"]!!
                .jsonObject["width"]!!
                .jsonPrimitive.content
                .toDouble(),
        )
        assertFalse(compact.content.contains("points"))
    }

    private fun snapshot(
        figures: List<String>,
        revision: Int = 1,
    ) = Json
        .parseToJsonElement(
            """{"documentId":"doc","revision":$revision,"figureCount":${figures.size},"selectedFigureIndices":[1],"figures":[${figures.joinToString(
                ",",
            )}] }""",
        ).jsonObject

    private fun figure(index: Int) =
        """{"id":"f$index","index":$index,"type":"rectangle","x":${index * 100},"y":0,"width":10,"height":10,"content":"label-$index","color":"#112233","points":[{"x":0,"y":0}]}"""

    private fun input(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun ids(page: kotlinx.serialization.json.JsonObject) =
        page["figures"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
}
