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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.LayoutWindowState
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.ui.workspace.WORKSPACE_PANEL_GAP
import de.heckenmann.danny.ui.workspace.WORKSPACE_PANEL_RESIZER_WIDTH
import io.mockk.coEvery
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Measure unclipped physical widths so clipping cannot hide a fractional-density overflow. */
class WorkspaceCanvasScaleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `fractional scaling keeps the canvas handle inside the viewport and respects manual resizing`() {
        val width = mutableStateOf(980)
        val port = composeProtocolTestPort()
        val settings = port.settings
        coEvery { settings.snapshotAsync() } returns SettingsSnapshot(uiScalePercent = 125, showPanelLabels = false)
        val deps = ComposeApplicationDependencies(port)
        val windows =
            defaultWindows().mapIndexed { index, window ->
                LayoutWindowState(window.id, index, visible = window.id == "canvas", preferredWidth = 1600.0)
            }
        compose.setContent {
            Box(Modifier.size(width.value.dp, 750.dp)) {
                DannyComposeApp(deps = deps, onCloseApplication = {}, persistedWindows = windows)
            }
        }
        compose.waitForIdle()
        val viewport = compose.onNodeWithTag("workspace-horizontal-list")
        val canvas = compose.onNodeWithTag("workspace-panel-content-canvas")
        val handle = compose.onNodeWithTag("workspace-panel-resizer-canvas")
        val chrome = (WORKSPACE_PANEL_GAP + WORKSPACE_PANEL_RESIZER_WIDTH) * 5 / 4
        // At 125%, consecutive whole-dp widths differ by at most two pixels.
        for (next in 980 downTo 970) {
            compose.runOnIdle { width.value = next }
            val space = viewport.fetchSemanticsNode().size.width - chrome
            val actual = canvas.fetchSemanticsNode().size.width
            assertTrue(space - actual in 0..1, "Canvas width $actual px, available $space px")
        }

        // A narrower user-selected width must survive the viewport growing again.
        val before = canvas.fetchSemanticsNode().size.width
        handle.performTouchInput { swipeLeft(startX = centerX, endX = centerX - 100f) }
        compose.waitForIdle()
        val manual = canvas.fetchSemanticsNode().size.width
        assertTrue(manual < before)
        compose.runOnIdle { width.value = 1000 }
        assertEquals(manual, canvas.fetchSemanticsNode().size.width)
    }
}
