/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files.pdf

import de.heckenmann.danny.protocol.PdfPageSize
import de.heckenmann.danny.protocol.PdfRasterSize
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
import kotlin.test.assertEquals

/** Exercises the preview without running a native parser or allocating a full-page bitmap. */
class PdfPreviewSessionTest {
    @Test
    fun `large viewport only renders bounded tiles for the requested page`() =
        runBlocking {
            val document = PreviewDocumentFixture()
            val frame = document.renderFitPage(1, 16_384, 8_192)
            // A two-to-one page fits in a capped square viewport and needs eight tiles.
            assertEquals(PdfRasterSize(2_048, 1_024), frame.size)
            assertEquals(8, frame.tiles.size)
            val pageIndexes = frame.tiles.keys.map { it.pageIndex }
            assertEquals(setOf(1), pageIndexes.toSet())
            assertEquals(2_048 * 1_024, frame.tiles.values.sumOf { it.size })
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
