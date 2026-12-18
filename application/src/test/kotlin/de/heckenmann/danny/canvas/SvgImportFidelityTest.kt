/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.canvas.svg.SvgImportService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SvgImportFidelityTest {
    private val importer = SvgImportService()

    @Test
    fun `rejects malformed view boxes even when fallback dimensions exist`() {
        for (box in listOf("", "0 0 100 nope", "0 0 10 10 20", "0,,0 10 10", "0 0 1e500 5", "NaN 0 1 1", "0 0 0 1")) {
            assertFailsWith<IllegalArgumentException>(box) {
                importer.importSvg("""<svg width="100" height="100" viewBox="$box"><rect width="5" height="5"/></svg>""")
            }
        }
    }

    @Test
    fun `positions text by the rendered baseline after scaling and warns on flattened spans`() {
        val result =
            importer.importSvg(
                """<svg viewBox="-1, 0 1e2,50"><text x="2" y="12">A<tspan x="4" dy="20">B</tspan></text></svg>""",
                targetWidth = 200.0,
                targetHeight = 100.0,
            )
        val label = result.figures.single()
        assertEquals("AB", label.content)
        assertEquals(6.0, label.x)
        assertEquals(24.0, label.y + CanvasTextRasterizer.measure(label.content, label.width).baseline, 0.001)
        assertTrue(result.warnings.any { "<tspan>" in it })
    }

    @Test
    fun `warns about group compositing and applies opacity to default fills and overridden fill opacity`() {
        val result =
            importer.importSvg(
                """<svg><g style="opacity:0.5" fill-opacity="0.5">
                <rect width="10" height="10"/>
                <rect width="10" height="10" fill-opacity="1"/>
            </g></svg>""",
            )
        assertEquals(listOf("#40000000", "#80000000"), result.figures.map { it.color })
        assertTrue(result.warnings.any { "group opacity" in it })
    }
}
