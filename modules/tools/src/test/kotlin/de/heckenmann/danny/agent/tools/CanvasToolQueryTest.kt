/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.canvas.CanvasToolMutationResult
import de.heckenmann.danny.agent.tools.canvas.CanvasToolQuery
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

    @Test
    fun `geometry reports rotated bounds selection viewport and free space`() {
        val source =
            Json
                .parseToJsonElement(
                    """{"documentId":"doc","revision":4,"figureCount":2,"selectedFigureIndices":[0],"viewGeneration":3,"viewRequests":[],
                "appliedView":{"generation":3,"appliedSequence":2,"scale":2,"offsetX":100,"offsetY":-50,"gridVisible":true,"mode":"SELECT","surfaceWidth":800,"surfaceHeight":600,"visible":true},
                "figures":[{"id":"rotated","index":0,"type":"rectangle","x":10,"y":20,"width":20,"height":10,"rotation":90,"strokeWidth":2,"strokeColor":"#000000"},
                {"id":"bent","index":1,"type":"line","x":100,"y":20,"width":100,"height":20,"points":[{"x":0,"y":0},{"x":100,"y":0}],"bend":{"x":0,"y":20},"strokeWidth":2}]}""",
                ).jsonObject
        val result =
            CanvasToolQuery.query(
                source,
                input("""{"detail":"summary","includeGeometry":true,"freeSpace":{"width":40,"height":30,"margin":4}}"""),
            )
        val geometry = Json.parseToJsonElement(result.content).jsonObject["geometry"]!!.jsonObject
        val projectedFigures = Json.parseToJsonElement(result.content).jsonObject["figures"]!!.jsonArray
        val rotated =
            projectedFigures.first().jsonObject["bounds"]!!.jsonObject
        val bent = projectedFigures.last().jsonObject["bounds"]!!.jsonObject
        val viewport = geometry["viewport"]!!.jsonObject
        val visible = viewport["worldBounds"]!!.jsonObject
        val candidates = geometry["freeSpace"]!!.jsonObject["candidates"]!!.jsonArray
        val selected = geometry["selectionBounds"]!!.jsonObject
        val document = geometry["documentBounds"]!!.jsonObject

        assertEquals(14.0, rotated["x"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(14.0, rotated["y"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(12.0, rotated["width"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(22.0, rotated["height"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(19.0, bent["y"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(12.0, bent["height"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(-50.0, visible["x"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(25.0, visible["y"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(400.0, visible["width"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals("current", viewport["status"]!!.jsonPrimitive.content)
        assertEquals(14.0, selected["x"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(22.0, document["height"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertTrue(geometry["stackingOrder"]!!.jsonPrimitive.content.contains("higher indices are in front"))
        assertTrue(candidates.isNotEmpty())
        assertTrue(
            candidates.size <= 9,
        )
        assertTrue(
            candidates.all { candidate ->
                val box = candidate.jsonObject
                val x = box["x"]!!.jsonPrimitive.content.toDouble()
                val y = box["y"]!!.jsonPrimitive.content.toDouble()
                val clearOfRotated = x + 40 <= 10 || x >= 30 || y + 30 <= 10 || y >= 40
                val clearOfBent = x + 40 <= 95 || x >= 205 || y + 30 <= 15 || y >= 35
                clearOfRotated && clearOfBent
            },
        )
    }

    @Test
    fun `geometry includes negative text bounds and keeps empty scene bounds absent`() {
        val source =
            Json
                .parseToJsonElement(
                    """{"documentId":"doc","revision":1,"figureCount":1,"selectedFigureIndices":[],"figures":[{"id":"label","index":0,"type":"text","x":-40,"y":-30,"width":80,"height":24,"content":"North west"}]}""",
                ).jsonObject
        val geometry =
            Json
                .parseToJsonElement(
                    CanvasToolQuery.query(source, input("""{"includeGeometry":true}""")).content,
                ).jsonObject["geometry"]!!
                .jsonObject
        val bounds = geometry["documentBounds"]!!.jsonObject
        val label =
            Json
                .parseToJsonElement(
                    CanvasToolQuery.query(source, input("""{"includeGeometry":true}""")).content,
                ).jsonObject["figures"]!!
                .jsonArray
                .single()
                .jsonObject["bounds"]!!
                .jsonObject
        val empty =
            Json
                .parseToJsonElement(
                    CanvasToolQuery.query(snapshot(emptyList()), input("""{"includeGeometry":true}""")).content,
                ).jsonObject["geometry"]!!
                .jsonObject

        assertEquals(-40.0, bounds["x"]!!.jsonPrimitive.content.toDouble())
        assertEquals(-30.0, bounds["y"]!!.jsonPrimitive.content.toDouble())
        assertEquals(80.0, label["width"]!!.jsonPrimitive.content.toDouble())
        assertFalse("documentBounds" in empty)
    }

    @Test
    fun `geometry distinguishes hidden stale and unavailable desktop views`() {
        val base =
            """{"documentId":"doc","revision":1,"figureCount":0,"selectedFigureIndices":[],"figures":[],
                "viewGeneration":3,"viewRequests":[],"appliedView":%s}"""

        fun geometry(
            view: String,
            requests: String = "[]",
            query: String = """{"detail":"summary","includeGeometry":true}""",
        ): kotlinx.serialization.json.JsonObject {
            val source = Json.parseToJsonElement(base.format(view).replace("\"viewRequests\":[]", "\"viewRequests\":$requests")).jsonObject
            return Json.parseToJsonElement(CanvasToolQuery.query(source, input(query)).content).jsonObject
        }

        val hidden = geometry("""{"generation":3,"surfaceWidth":0,"surfaceHeight":0,"visible":false}""")
        val stale =
            geometry(
                """{"generation":3,"scale":1,"offsetX":0,"offsetY":0,"surfaceWidth":10,"surfaceHeight":10,"visible":true}""",
                "[{\"sequence\":1}]",
                """{"detail":"summary","includeGeometry":true,"freeSpace":{"width":2,"height":2}}""",
            )
        assertEquals(
            "hidden",
            hidden["geometry"]!!
                .jsonObject["viewport"]!!
                .jsonObject["status"]!!
                .jsonPrimitive.content,
        )
        assertEquals(
            "stale",
            stale["geometry"]!!
                .jsonObject["viewport"]!!
                .jsonObject["status"]!!
                .jsonPrimitive.content,
        )
        assertTrue(
            stale["geometry"]!!
                .jsonObject["freeSpace"]!!
                .jsonObject["candidates"]!!
                .jsonArray
                .isEmpty(),
        )
        val legacy = geometry("""{"generation":3}""")
        assertEquals(
            "unavailable",
            legacy["geometry"]!!
                .jsonObject["viewport"]!!
                .jsonObject["status"]!!
                .jsonPrimitive.content,
        )
        val unavailable = base.format("null").replace("\"appliedView\":null", "\"appliedView\":null")
        val source = Json.parseToJsonElement(unavailable).jsonObject
        val result = CanvasToolQuery.query(source, input("""{"includeGeometry":true}"""))
        assertEquals(
            "unavailable",
            Json
                .parseToJsonElement(
                    result.content,
                ).jsonObject["geometry"]!!
                .jsonObject["viewport"]!!
                .jsonObject["status"]!!
                .jsonPrimitive.content,
        )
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
