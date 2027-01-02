/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfRasterSize
import de.heckenmann.danny.protocol.PdfScaleMode
import de.heckenmann.danny.protocol.PdfTileRequest
import de.heckenmann.danny.protocol.PdfViewerDocument
import de.heckenmann.danny.protocol.PdfViewerPort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** Exercises the preview without running a native parser or allocating a full-page bitmap. */
class PdfPreviewSessionTest {
    @Test
    fun `large viewport only renders bounded tiles for the requested page`() =
        runBlocking {
            val document = PreviewDocumentFixture()
            val frame = document.renderPageViewport(1, 16_384, 8_192, PdfScaleMode.FIT_PAGE, 1.0, 0)
            // A two-to-one page fits in a capped square viewport and needs eight tiles.
            assertEquals(PdfRasterSize(2_048, 1_024), frame.size)
            assertEquals(8, frame.tiles.size)
            val pageIndexes = frame.tiles.keys.map { it.pageIndex }
            assertEquals(setOf(1), pageIndexes.toSet())
            assertEquals(2_048 * 1_024, frame.tiles.values.sumOf { it.size })
        }

    @Test
    fun `fit width and manual zoom render only visible page tiles`() =
        runBlocking {
            val document = PreviewDocumentFixture()
            val fitWidth = document.renderPageViewport(1, 800, 200, PdfScaleMode.FIT_WIDTH, 1.0, 0)
            assertEquals(PdfRasterSize(800, 400), fitWidth.size)
            assertEquals(2, fitWidth.tiles.size)

            val zoomed = document.renderPageViewport(1, 800, 200, PdfScaleMode.MANUAL, 100.0, 600)
            assertEquals(PdfRasterSize(1_600, 800), zoomed.size)
            assertEquals(
                setOf(512),
                zoomed.tiles.keys
                    .map { it.top }
                    .toSet(),
            )
            assertEquals(
                setOf(0, 512),
                zoomed.tiles.keys
                    .map { it.left }
                    .toSet(),
            )
            val right = document.renderPageViewport(1, 800, 200, PdfScaleMode.MANUAL, 100.0, 600, 800)
            assertEquals(
                setOf(512, 1024, 1536),
                right.tiles.keys
                    .map { it.left }
                    .toSet(),
            )
        }

    @Test
    fun `dismissing the preview closes its staged revision once`() =
        runBlocking {
            val document = PreviewDocumentFixture()
            val opened = CompletableDeferred<String>()
            val viewing = CompletableDeferred<Unit>()
            val port =
                PdfViewerPort { id ->
                    opened.complete(id)
                    document
                }
            val preview =
                launch {
                    port.withPreviewDocument("selected-file") {
                        viewing.complete(Unit)
                        awaitCancellation()
                    }
                }
            // Wait until the modal owns the document before simulating dismissal.
            withTimeout(5_000) {
                viewing.await()
                assertEquals("selected-file", opened.await())
            }
            preview.cancelAndJoin()
            assertEquals(1, document.closeCount)
        }

    @Test
    fun `cancelling while opening closes the document after open returns`() =
        runBlocking {
            val document = PreviewDocumentFixture()
            val opening = CountDownLatch(1)
            val releaseOpen = CountDownLatch(1)
            val port =
                PdfViewerPort {
                    opening.countDown()
                    check(releaseOpen.await(5, TimeUnit.SECONDS))
                    document
                }
            val preview = launch { port.withPreviewDocument("selected-file") { error("Cancelled preview must not render") } }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                check(opening.await(5, TimeUnit.SECONDS))
            }
            preview.cancel()
            releaseOpen.countDown()
            preview.join()
            assertEquals(1, document.closeCount)
        }

    private class PreviewDocumentFixture : PdfViewerDocument {
        override val pages = listOf(PdfPageSize(8f, 12f), PdfPageSize(16f, 8f))

        /** Verifies that cancelling a viewer releases exactly one lease. */
        var closeCount = 0
            private set

        override fun render(request: PdfTileRequest): ByteArray = ByteArray(request.byteCount)

        override fun close() {
            closeCount++
        }
    }
}
