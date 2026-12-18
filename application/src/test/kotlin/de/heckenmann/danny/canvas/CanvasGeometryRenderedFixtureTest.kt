/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CanvasGeometryRenderedFixtureTest {
    @Test
    fun `model bounds track rendered rotated rectangle`() {
        val snapshot =
            CanvasSnapshot(
                figureCount = 1,
                zoomPercent = 100,
                gridVisible = true,
                figures =
                    listOf(
                        CanvasFigureSnapshot(
                            index = 0,
                            type = "rectangle",
                            x = 100.0,
                            y = 80.0,
                            width = 60.0,
                            height = 20.0,
                            color = "#FFFFFFFF",
                            rotation = 45.0,
                        ),
                    ),
            )
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns Json.encodeToString(snapshot)
        val modelBounds =
            Json
                .parseToJsonElement(
                    CanvasTool(port)
                        .execute(
                            """{"action":"get","query":{"includeGeometry":true}}""",
                            emptyMap(),
                        ).content,
                ).jsonObject["figures"]!!
                .jsonArray
                .single()
                .jsonObject["bounds"]!!
                .jsonObject
        val bytes = CanvasPngRenderer.render(snapshot, 320, 240)

        Image.makeFromEncoded(bytes).use { image ->
            Bitmap.makeFromImage(image).use { bitmap ->
                val colored =
                    (0 until bitmap.height).flatMap { y ->
                        (0 until bitmap.width).mapNotNull { x ->
                            if (bitmap.getColor(x, y) == 0xFFFFFFFF.toInt()) x to y else null
                        }
                    }
                val actualLeft = colored.minOf { it.first }.toDouble()
                val actualTop = colored.minOf { it.second }.toDouble()
                val actualRight = colored.maxOf { it.first }.toDouble() + 1.0
                val actualBottom = colored.maxOf { it.second }.toDouble() + 1.0
                val expectedLeft = modelBounds["x"]!!.jsonPrimitive.content.toDouble()
                val expectedTop = modelBounds["y"]!!.jsonPrimitive.content.toDouble()
                val expectedRight = expectedLeft + modelBounds["width"]!!.jsonPrimitive.content.toDouble()
                val expectedBottom = expectedTop + modelBounds["height"]!!.jsonPrimitive.content.toDouble()

                assertTrue(kotlin.math.abs(actualLeft - expectedLeft) <= 2.0, "left: rendered=$actualLeft, reported=$expectedLeft")
                assertTrue(kotlin.math.abs(actualTop - expectedTop) <= 2.0)
                assertTrue(kotlin.math.abs(actualRight - expectedRight) <= 2.0)
                assertTrue(kotlin.math.abs(actualBottom - expectedBottom) <= 2.0)
            }
        }
    }

    @Test
    fun `model bounds track rendered bent line`() {
        val snapshot =
            CanvasSnapshot(
                figureCount = 1,
                zoomPercent = 100,
                gridVisible = true,
                figures =
                    listOf(
                        CanvasFigureSnapshot(
                            index = 0,
                            type = "line",
                            x = 100.0,
                            y = 80.0,
                            width = 100.0,
                            height = 40.0,
                            color = "#FFFFFFFF",
                            strokeWidth = 4.0,
                            points = listOf(CanvasPoint(0.0, 0.0), CanvasPoint(100.0, 0.0)),
                            bend = CanvasPoint(0.0, 40.0),
                        ),
                    ),
            )
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns Json.encodeToString(snapshot)
        val modelBounds =
            Json
                .parseToJsonElement(
                    CanvasTool(port)
                        .execute(
                            """{"action":"get","query":{"includeGeometry":true}}""",
                            emptyMap(),
                        ).content,
                ).jsonObject["figures"]!!
                .jsonArray
                .single()
                .jsonObject["bounds"]!!
                .jsonObject
        val bytes = CanvasPngRenderer.render(snapshot, 320, 240)

        Image.makeFromEncoded(bytes).use { image ->
            Bitmap.makeFromImage(image).use { bitmap ->
                val colored =
                    (0 until bitmap.height).flatMap { y ->
                        (0 until bitmap.width).mapNotNull { x ->
                            if (bitmap.getColor(x, y) == 0xFFFFFFFF.toInt()) x to y else null
                        }
                    }
                val actualLeft = colored.minOf { it.first }.toDouble()
                val actualTop = colored.minOf { it.second }.toDouble()
                val actualRight = colored.maxOf { it.first }.toDouble() + 1.0
                val actualBottom = colored.maxOf { it.second }.toDouble() + 1.0
                val expectedLeft = modelBounds["x"]!!.jsonPrimitive.content.toDouble()
                val expectedTop = modelBounds["y"]!!.jsonPrimitive.content.toDouble()
                val expectedRight = expectedLeft + modelBounds["width"]!!.jsonPrimitive.content.toDouble()
                val expectedBottom = expectedTop + modelBounds["height"]!!.jsonPrimitive.content.toDouble()

                assertTrue(kotlin.math.abs(actualLeft - expectedLeft) <= 2.0)
                assertTrue(kotlin.math.abs(actualTop - expectedTop) <= 2.0)
                assertTrue(kotlin.math.abs(actualRight - expectedRight) <= 2.0)
                assertTrue(kotlin.math.abs(actualBottom - expectedBottom) <= 2.0)
            }
        }
    }
}
