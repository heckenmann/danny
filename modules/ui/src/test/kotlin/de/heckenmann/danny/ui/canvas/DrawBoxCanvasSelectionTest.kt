/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import io.ak1.drawbox.domain.model.Mode
import io.mockk.every
import io.mockk.mockk
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrawBoxCanvasSelectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `selection uses theme accent and preserves overlapping figure pixels`() {
        val lightScheme = lightColorScheme(primary = Color(0xFF174EA6))
        val darkScheme = darkColorScheme(primary = Color(0xFF9FC3FF))
        assertEquals(lightScheme.primary, lightScheme.canvasSelectionStyle().accent)
        assertEquals(darkScheme.primary, darkScheme.canvasSelectionStyle().accent)

        val snapshot =
            CanvasSnapshot(
                revision = 1,
                figureCount = 3,
                zoomPercent = 100,
                gridVisible = false,
                selectedFigureIndices = setOf(1, 2),
                figures =
                    listOf(
                        CanvasFigureSnapshot(0, "rectangle", 20.0, 20.0, 180.0, 150.0, color = "#ff0000"),
                        CanvasFigureSnapshot(
                            1,
                            "rectangle",
                            40.0,
                            40.0,
                            100.0,
                            80.0,
                            color = "#00000000",
                            strokeWidth = 2.0,
                            strokeColor = "#00ff00",
                        ),
                        CanvasFigureSnapshot(2, "rectangle", 130.0, 60.0, 50.0, 50.0, color = "#0000ff"),
                    ),
            )

        // Keep the Compose host mounted when switching theme or selection.
        val content = mutableStateOf(snapshot to lightScheme)
        show { content.value }
        listOf(lightScheme, darkScheme).forEach { scheme ->
            compose.runOnIdle { content.value = snapshot to scheme }
            val selectedPixels = compose.onNodeWithTag("DrawBox canvas").captureToImage().toPixelMap()
            compose.runOnIdle { content.value = snapshot.copy(selectedFigureIndices = emptySet()) to scheme }
            val unselectedPixels = compose.onNodeWithTag("DrawBox canvas").captureToImage().toPixelMap()
            assertEquals(unselectedPixels[80, 80], selectedPixels[80, 80], "Selection must preserve the overlapping red figure")
            assertEquals(unselectedPixels[155, 85], selectedPixels[155, 85], "Selection must preserve the filled figure")
            assertEquals(Color.Red, selectedPixels[80, 80], "The transparent selected figure must reveal the red figure")
            assertTrue(hasAccentPixel(selectedPixels, scheme.primary), "Selection handles must use the visible theme accent")
        }
    }

    @Test
    fun `selection leaves alpha image transparency and theme-colored handles visible`() {
        val imageBytes = transparentImageBytes()
        val workspace = mockk<WorkspaceFilePort>()
        val size = imageBytes.size.toLong()
        // Stream the same real PNG the UI renders, without the legacy whole-file RPC.
        every { workspace.listFiles() } returns
            listOf(WorkspaceFile("alpha", "alpha.png", "alpha.png", "image/png", size, null, "now", "now"))
        every { workspace.openFileRead("alpha") } returns WorkspaceFileRead("alpha-ticket", size)
        every { workspace.readFileRange("alpha-ticket", 0, imageBytes.size) } returns imageBytes
        every { workspace.readFileRange("alpha-ticket", size, 1) } returns byteArrayOf()
        every { workspace.closeFileRead("alpha-ticket") } returns Unit
        val scheme = darkColorScheme(primary = Color(0xFF9FC3FF))
        val snapshot =
            CanvasSnapshot(
                revision = 1,
                figureCount = 2,
                zoomPercent = 100,
                gridVisible = false,
                selectedFigureIndices = setOf(1),
                figures =
                    listOf(
                        CanvasFigureSnapshot(0, "rectangle", 20.0, 20.0, 180.0, 150.0, color = "#ff0000"),
                        CanvasFigureSnapshot(1, "image", 40.0, 40.0, 100.0, 80.0, content = "alpha.png"),
                    ),
            )

        val content = mutableStateOf(snapshot to scheme)
        show(workspace) { content.value }
        compose.waitUntil(5_000) {
            compose.onNodeWithTag("DrawBox canvas").captureToImage().toPixelMap()[60, 80] == Color.Green
        }
        val selectedPixels = compose.onNodeWithTag("DrawBox canvas").captureToImage().toPixelMap()
        compose.runOnIdle { content.value = snapshot.copy(selectedFigureIndices = emptySet()) to scheme }
        val unselectedPixels = compose.onNodeWithTag("DrawBox canvas").captureToImage().toPixelMap()

        assertEquals(unselectedPixels[110, 80], selectedPixels[110, 80], "The transparent image region must reveal the red figure")
        assertEquals(Color.Red, selectedPixels[110, 80])
        assertTrue(hasAccentPixel(selectedPixels, scheme.primary), "Selection handles must use the visible theme accent")
    }

    private fun show(
        workspace: WorkspaceFilePort = mockk(),
        content: () -> Pair<CanvasSnapshot, ColorScheme>,
    ) {
        compose.setContent {
            val (snapshot, colorScheme) = content()
            MaterialTheme(colorScheme = colorScheme) {
                CanvasSurface(
                    snapshot,
                    workspace,
                    Mode.SELECT,
                    true,
                    {},
                    { _, _, _ -> error("Unexpected stroke") },
                    Modifier.size(260.dp, 240.dp),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun hasAccentPixel(
        pixels: androidx.compose.ui.graphics.PixelMap,
        accent: Color,
    ): Boolean = (0 until pixels.height).any { y -> (0 until pixels.width).any { x -> pixels[x, y] == accent } }

    private fun transparentImageBytes(): ByteArray =
        Surface.makeRasterN32Premul(16, 16).use { surface ->
            surface.canvas.clear(0)
            Paint().use { paint ->
                paint.color = Color.Green.toArgb()
                surface.canvas.drawRect(Rect.makeXYWH(0f, 0f, 8f, 16f), paint)
            }
            surface.makeImageSnapshot().use { image ->
                checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { data -> data.bytes }
            }
        }
}
