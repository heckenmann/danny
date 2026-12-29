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
