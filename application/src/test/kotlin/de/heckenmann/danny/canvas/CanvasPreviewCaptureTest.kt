/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasEdit
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CanvasPreviewCaptureTest {
    @Test
    fun `preview is revision checked and does not change canvas presentation or history`() =
        withCanvasService { service, _ ->
            val drawing = service.drawRect(20.0, 30.0, 80.0, 50.0, "#ffffff", null)
            val selected = service.applyEdit(CanvasEdit(revision = drawing.revision, selection = setOf(0), documentId = drawing.documentId))
            val before = service.snapshot()
            val preview = service.capturePreview(before.revision, CanvasPreviewRegion(40.0, 45.0, 40.0, 30.0))
            val after = service.snapshot()

            assertEquals(before.revision, preview.revision)
            assertEquals(40, preview.image.width)
            assertEquals(30, preview.image.height)
            Image.makeFromEncoded(preview.image.bytes).use { image ->
                assertEquals(40, image.width)
                assertEquals(30, image.height)
            }
            assertEquals(before, after)
            assertEquals(selected.selectedFigureIndices, after.selectedFigureIndices)
            assertFailsWith<IllegalArgumentException> { service.capturePreview(before.revision - 1, null) }
        }
}
