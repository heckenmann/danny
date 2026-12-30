/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.PdfViewerPort
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

/** Verifies visible paging and cleanup with deterministic raster data instead of a native parser. */
class ComposePdfPreviewTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `preview paints the selected page and releases it on dismissal`() {
        val visible = mutableStateOf(true)
        val closed = AtomicBoolean()
        val document =
            object : PdfViewerDocument {
                override val pages = List(2) { PdfPageSize(300f, 300f) }

                override fun render(request: PdfTileRequest): ByteArray =
                    ByteArray(request.byteCount).also { pixels ->
                        // PDFium's red channel is byte two; use distinct colors on the two pages.
                        val channel = if (request.pageIndex == 0) 2 else 1
                        for (offset in channel until pixels.size step 4) pixels[offset] = -1
                    }

                override fun close() {
                    closed.set(true)
                }
            }
        val port = PdfViewerPort { document }
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(360.dp, 280.dp)) {
                    if (visible.value) ComposePdfPreview(port, "test-pdf")
                }
            }
        }

        assertPaintedPage(1, Color.Red)
        compose.onNodeWithText("Next page").performClick()
        assertPaintedPage(2, Color.Green)
        compose.onNodeWithText("Fit width").performClick()
        assertPaintedPage(2, Color.Green)
        compose.onNodeWithText("Zoom in").performClick()
        // The fit-width page is 360 px wide for a 300-unit document at test density.
        val expected = with(compose.density) { (360.dp.roundToPx() / 300.0 * 1.25 * 100).toInt() }
        compose.onNodeWithText("$expected%").assertExists()
        compose.onNodeWithText("Zoom out").performClick()
        val fit = with(compose.density) { (360.dp.roundToPx() / 300.0 * 100).toInt() }
        compose.onNodeWithText("$fit%").assertExists()
        val pageInput = compose.onNodeWithContentDescription("Page number")
        pageInput.performTextClearance()
        pageInput.performTextInput("1")
        compose.onNodeWithText("Go").performClick()
        assertPaintedPage(1, Color.Red)
        compose.runOnIdle { visible.value = false }
        compose.waitUntil(5_000) { closed.get() }
    }

    @Test
    fun `failed render closes the document before retry opens a new session`() {
        val attempts = AtomicInteger()
        val closed = AtomicInteger()
        val port =
            PdfViewerPort {
                val attempt = attempts.incrementAndGet()
                check(closed.get() == attempt - 1)
                object : PdfViewerDocument {
                    override val pages = listOf(PdfPageSize(300f, 300f))

                    override fun render(request: PdfTileRequest): ByteArray {
                        if (attempt == 1) error("unreadable page")
                        return ByteArray(request.byteCount)
                    }

                    override fun close() {
                        closed.incrementAndGet()
                    }
                }
            }
        compose.setContent {
            MaterialTheme { ComposePdfPreview(port, "retry", Modifier.size(480.dp, 400.dp)) }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Check that the file is a readable PDF, then try again.").assertExists()
        assertEquals(1, closed.get())
        compose.onNodeWithText("Retry").performClick()
        assertPaintedPage(1, Color.Black)
        assertEquals(2, attempts.get())
        assertEquals(1, closed.get())
    }

    @Test
    fun `both zoom directions follow the current fit after a previous manual zoom`() {
        val renderedWidth = AtomicInteger()
        val document =
            object : PdfViewerDocument {
                override val pages = listOf(PdfPageSize(600f, 800f))

                override fun render(request: PdfTileRequest): ByteArray {
                    renderedWidth.set(request.pageWidth)
                    return ByteArray(request.byteCount)
                }

                override fun close() = Unit
            }
        val port = PdfViewerPort { document }
        compose.setContent {
            MaterialTheme { ComposePdfPreview(port, "zoom", Modifier.size(480.dp, 420.dp)) }
        }
        assertPaintedPage(1, Color.Black)
        val pageWidth = renderedWidth.get()
        val fullWidth = with(compose.density) { 480.dp.roundToPx() }
        for ((fit, expected) in listOf("Fit width" to fullWidth, "Fit page" to pageWidth)) {
            for (increase in listOf(true, false)) {
                compose.onNodeWithText(fit).performClick()
                compose.waitUntil(5_000) { renderedWidth.get() == expected }
                assertPaintedPage(1, Color.Black)
                compose.onNodeWithText(if (increase) "Zoom in" else "Zoom out").performClick()
                compose.waitUntil(5_000) {
                    if (increase) renderedWidth.get() > expected else renderedWidth.get() < expected
                }
            }
        }
    }

    private fun assertPaintedPage(
        number: Int,
        color: Color,
    ) {
        val label = "PDF page $number"
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty() }
        val image = compose.onNodeWithContentDescription(label).captureToImage().toPixelMap()
        assertEquals(color, image[image.width / 2, image.height / 2])
    }
}
