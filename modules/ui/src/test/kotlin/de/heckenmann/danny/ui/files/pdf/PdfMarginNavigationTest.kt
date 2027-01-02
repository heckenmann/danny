/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.PdfViewerPort
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertTrue

/** Check physical margins on a clipped, narrow viewer using real Compose scrolling. */
class PdfMarginNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `zoomed pages can pan to either edge and changing page resets the horizontal offset`() {
        val requests = CopyOnWriteArrayList<PdfTileRequest>()
        val document =
            object : PdfViewerDocument {
                override val pages = List(2) { PdfPageSize(400f, 600f) }

                override fun render(request: PdfTileRequest): ByteArray {
                    requests += request
                    return ByteArray(request.byteCount).also { pixels ->
                        for (offset in pixels.indices step 4) {
                            val x = request.left + (offset / 4) % request.width
                            if (x < 20) pixels[offset + 2] = -1
                            if (x >= request.pageWidth - 20) pixels[offset + 1] = -1
                        }
                    }
                }

                override fun close() = Unit
            }
        val port = PdfViewerPort { document }
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(400.dp, 420.dp)) {
                    ComposePdfPreview(port, "margins")
                }
            }
        }

        fun awaitMargin(
            page: Int,
            right: Boolean,
        ) {
            val label = "PDF page $page"
            compose.waitUntil(5_000) {
                if (compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isEmpty()) return@waitUntil false
                val image = compose.onNodeWithContentDescription(label).captureToImage().toPixelMap()
                val x = if (right) image.width - 6 else 5
                image[x, image.height / 2] == if (right) Color.Green else Color.Red
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("PDF page 1")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Fit width").performClick()
        awaitMargin(1, false)
        val width = with(compose.density) { 400.dp.roundToPx() }
        repeat(2) { compose.onNodeWithText("Zoom in").performClick() }
        compose.waitUntil(5_000) { requests.any { it.pageWidth >= width * 1.55 } }
        awaitMargin(1, false)
        val page = compose.onNodeWithContentDescription("PDF page 1")
        page.performTouchInput { swipeLeft() }
        awaitMargin(1, true)
        assertTrue(requests.any { it.left > 0 && it.left + it.width == it.pageWidth })
        page.performTouchInput { swipeRight() }
        awaitMargin(1, false)
        page.performTouchInput { swipeLeft() }
        awaitMargin(1, true)
        compose.onNodeWithText("Next page").performClick()
        awaitMargin(2, false)
    }
}
