/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasTextRasterizerTest {
    @Test
    fun `measurement reports wrapping bounds baseline and rendered overflow`() {
        val result = CanvasTextRasterizer.measure("Unicode 🙂 text that wraps across several lines", width = 70.0)

        assertTrue(result.width > 0.0)
        assertTrue(result.height > 0.0)
        assertTrue(result.baseline > 0.0)
        assertTrue(result.longestLine <= result.width)
        assertTrue(result.lineCount > 2)
        assertTrue(result.overflow)
        assertEquals(false, result.truncated)
    }

    @Test
    fun `measurement bounds very large inputs and accepts empty text`() {
        val empty = CanvasTextRasterizer.measure("", width = null)
        val bounded = CanvasTextRasterizer.measure("a".repeat(32_769), width = 120.0)

        assertTrue(empty.height > 0.0)
        assertEquals(true, bounded.truncated)
        assertTrue(bounded.lineCount > 0)
        assertFailsWith<IllegalArgumentException> { CanvasTextRasterizer.measure("text", width = 1_000_001.0) }
    }

    @Test
    fun `measurement reports long unbroken words that exceed the requested width`() {
        val result = CanvasTextRasterizer.measure("W".repeat(200), width = 64.0)

        assertTrue(result.overflow)
        assertTrue(result.longestLine > result.width || result.lineCount > 2)
    }

    @Test
    fun `measurement height agrees with PNG glyph bounds within one font line`() {
        val text = "Café 🙂\nSecond line"
        val measurement = CanvasTextRasterizer.measure(text, width = 120.0)
        val figure = CanvasFigureSnapshot(0, "text", 20.0, 20.0, 120.0, 80.0, content = text, color = "#FFFFFFFF")
        val snapshot = CanvasSnapshot(1, 100, true, figures = listOf(figure))
        val bytes = CanvasPngRenderer.render(snapshot, 240, 160)

        Image.makeFromEncoded(bytes).use { image ->
            Bitmap.makeFromImage(image).use { bitmap ->
                val ink =
                    (0 until bitmap.height).flatMap { y ->
                        (0 until bitmap.width).mapNotNull { x ->
                            (x to y).takeIf { bitmap.getColor(x, y) != 0xFF191A21.toInt() }
                        }
                    }
                val renderedHeight = ink.maxOf { it.second } - ink.minOf { it.second } + 1
                assertTrue(measurement.lineCount == 2)
                assertTrue(kotlin.math.abs(renderedHeight - measurement.height) <= 16.0)
            }
        }
    }
}
