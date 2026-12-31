/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.LayoutWindowState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks Compose frames, not native window presentation or GPU latency. */
class WorkspaceResizeFrameTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `close action and watermark follow the shell on each resize frame`() {
        val deps = ComposeApplicationDependencies(composeProtocolTestPort())
        val hidden = defaultWindows().mapIndexed { index, window -> LayoutWindowState(window.id, index, visible = false) }
        val size = mutableStateOf(DpSize(960.dp, 750.dp))
        compose.setContent {
            Box(Modifier.size(size.value)) {
                DannyComposeApp(deps = deps, onCloseApplication = {}, persistedWindows = hidden)
            }
        }
        compose.waitForIdle()
        val shell = compose.onNodeWithTag("workspace-shell")
        val close = compose.onNodeWithContentDescription("Close application")
        val gap = shell.getUnclippedBoundsInRoot().bottom - close.getUnclippedBoundsInRoot().bottom
        assertTrue(gap > 0.dp)
        // The SVG loads on the IO dispatcher. Never compare two blank backgrounds.
        compose.waitUntil(timeoutMillis = 5_000) {
            watermark(shell.captureToImage().toPixelMap()).distinct().size > 1
        }
        val initial = shell.captureToImage().toPixelMap()
        val reference = watermark(initial)
        val closeReference = closePixels(initial)
        assertTrue(closeReference.distinct().size > 1, "Missing close action")

        compose.mainClock.autoAdvance = false
        try {
            // Exercise a vertical edge and a corner in both directions without settling between steps.
            for (dx in listOf(0, 17)) {
                for (step in (1..10) + (9 downTo 0)) {
                    val target = DpSize((960 - dx * step).dp, (750 - 17 * step).dp)
                    compose.runOnIdle { size.value = target }
                    compose.mainClock.advanceTimeByFrame()
                    val bounds = shell.getUnclippedBoundsInRoot()
                    assertEquals(target, DpSize(bounds.right - bounds.left, bounds.bottom - bounds.top))
                    val button = close.assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertEquals(gap, bounds.bottom - button.bottom, "Close action lagged at $target")
                    val frame = shell.captureToImage().toPixelMap()
                    assertTrue(closeReference.contentEquals(closePixels(frame)), "Close action changed at $target")
                    assertTrue(reference.contentEquals(watermark(frame)), "Watermark moved or disappeared at $target")
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    // The bottom of the rail has a 12 dp margin and a 36 dp action at the test rule's default density.
    private fun closePixels(image: PixelMap) =
        IntArray(120 * 36) { index -> image[12 + index % 120, image.height - 13 - index / 120].toArgb() }

    // Sample inside the rounded border and away from scrollbars. The logo intentionally extends past both edges.
    private fun watermark(image: PixelMap) =
        IntArray(64 * 50) { index ->
            val x = image.width - 32 - (index % 64) * 4
            val y = image.height - 32 - (index / 64) * 4
            image[x, y].toArgb()
        }
}
