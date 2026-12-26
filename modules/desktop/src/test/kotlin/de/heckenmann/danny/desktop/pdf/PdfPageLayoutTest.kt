/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop.pdf

import de.heckenmann.danny.protocol.PdfPageLayout
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfScaleMode
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfVisibleArea
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Exercises zoom geometry, visible clipping and the two raster-cache limits. */
class PdfPageLayoutTest {
    @Test
    fun `fit page fit width and manual zoom preserve page aspect ratio`() {
        val page = PdfPageSize(600f, 800f)
        val viewport = PdfRasterSize(900, 600)
        assertEquals(PdfRasterSize(450, 600), PdfPageLayout.rasterSize(page, viewport, PdfScaleMode.FIT_PAGE))
        assertEquals(PdfRasterSize(900, 1200), PdfPageLayout.rasterSize(page, viewport, PdfScaleMode.FIT_WIDTH))
        assertEquals(PdfRasterSize(1200, 1600), PdfPageLayout.rasterSize(page, viewport, PdfScaleMode.MANUAL, 2.0))
        assertEquals(
            PdfRasterSize(16384, 32768),
            PdfPageLayout.rasterSize(PdfPageSize(100f, 200f), viewport, PdfScaleMode.MANUAL, 10_000.0),
        )
        assertFailsWith<IllegalArgumentException> {
            PdfPageLayout.rasterSize(page, viewport, PdfScaleMode.MANUAL, Double.NaN)
        }
    }

    @Test
    fun `only intersecting grid tiles are requested and thin edges are clipped`() {
        val raster = PdfRasterSize(1280, 600)
        val visible = PdfVisibleArea(1040, 500, Int.MAX_VALUE, Int.MAX_VALUE)
        assertEquals(
            listOf(
                PdfTileRequest(2, 256, 512, 1024, 0, 1280, 600),
                PdfTileRequest(2, 256, 88, 1024, 512, 1280, 600),
            ),
            PdfPageLayout.tiles(2, raster, visible).toList(),
        )
        assertEquals(emptyList(), PdfPageLayout.tiles(2, raster, PdfVisibleArea(-20, -10, 0, 100)).toList())
        val huge = PdfRasterSize(32768, 32768)
        assertEquals(
            PdfTileRequest(0, 512, 512, 32256, 32256, 32768, 32768),
            PdfPageLayout.tiles(0, huge, PdfVisibleArea(32767, 32767, 32768, 32768)).single(),
        )
    }

    @Test
    fun `cache evicts least recent tiles under entry and byte pressure`() {
        val first = PdfTileRequest(0, 2, 2, 0, 0, 8, 8)
        val next = first.copy(pageIndex = 1)
        val last = first.copy(pageIndex = 2)
        val large = first.copy(width = 8, height = 8)
        val pixels = ByteArray(first.byteCount)
        val cache = PdfTileCache(byteBudget = 32, entryBudget = 3)
        cache.put(first, pixels)
        cache.put(next, pixels)
        assertSame(pixels, cache[first])
        cache.put(last, pixels)
        assertNull(cache[next])
        cache.put(large, ByteArray(large.byteCount))
        assertNull(cache[large])
        assertSame(pixels, cache[first])
        cache.clear()
        assertNull(cache[first])

        val cap = PdfTileCache(byteBudget = 1024, entryBudget = 1)
        cap.put(first, pixels)
        cap.put(last, pixels)
        assertNull(cap[first])
        assertSame(pixels, cap[last])
        assertNull(cap[last.copy(pageWidth = 9)])
    }
}
