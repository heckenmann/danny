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
import androidx.compose.ui.graphics.Color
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
import de.heckenmann.danny.protocol.SettingsSnapshot
import de.heckenmann.danny.protocol.ThemeMode
import de.heckenmann.danny.ui.theme.dannyDarkColorScheme
import de.heckenmann.danny.ui.theme.dannyLightColorScheme
import de.heckenmann.danny.ui.workspace.WORKSPACE_PANEL_GAP
import de.heckenmann.danny.ui.workspace.WORKSPACE_PANEL_RESIZER_WIDTH
import io.mockk.coEvery
import io.mockk.every
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

/** Checks the workspace-to-host color and live panel bounds, not native presentation. */
class WorkspaceHostResizeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `theme changes update the host color without recreating the workspace`() {
        val port = composeProtocolTestPort()
        val settings = port.settings
        val initial = SettingsSnapshot(uiThemeMode = ThemeMode.LIGHT)
        // The workspace registers before child panels; target its settings subscription.
        val listeners = mutableListOf<(SettingsSnapshot) -> Unit>()
        coEvery { settings.snapshotAsync() } returns initial
        every { settings.addChangeListener(capture(listeners)) } returns AutoCloseable {}
        val deps = ComposeApplicationDependencies(port)
        val light = dannyLightColorScheme().background
        val dark = dannyDarkColorScheme().background
        var hostColor = light
        val hidden = defaultWindows().mapIndexed { index, window -> LayoutWindowState(window.id, index, visible = false) }
        compose.setContent {
            DannyComposeApp(
                deps = deps,
                onCloseApplication = {},
                persistedWindows = hidden,
                onWindowBackgroundChanged = { hostColor = it },
            )
        }
        compose.waitForIdle()
        val shell = compose.onNodeWithTag("workspace-shell")

        // Sample the outside margin, not the watermark, icons or text.
        fun checkColor(expected: Color) {
            assertEquals(expected.toArgb(), shell.captureToImage().toPixelMap()[2, 2].toArgb())
            compose.runOnIdle { assertEquals(expected, hostColor) }
        }

        checkColor(light)
        compose.runOnIdle { listeners.first()(initial.copy(uiThemeMode = ThemeMode.DARK)) }
        checkColor(dark)
        compose.runOnIdle { listeners.first()(initial) }
        checkColor(light)
    }

    @Test
    fun `oversized canvas fits the current viewport on every resize frame`() = checkCanvasResize(1600)

    @Test
    fun `canvas tracks the first frame across the preferred width threshold`() = checkCanvasResize(630)

    @Test
    fun `constrained canvas retains the gap before another panel during resize`() = checkCanvasResize(1600, withNeighbor = true)

    private fun checkCanvasResize(
        preferredWidth: Int,
        withNeighbor: Boolean = false,
    ) {
        val deps = ComposeApplicationDependencies(composeProtocolTestPort())
        val windows =
            defaultWindows().mapIndexed { index, window ->
                LayoutWindowState(
                    window.id,
                    order = if (window.id == "canvas") 0 else index + 1,
                    visible = window.id == "canvas" || (withNeighbor && window.id == "todos"),
                    preferredWidth = preferredWidth.toDouble(),
                )
            }
        val size = mutableStateOf(DpSize(960.dp, 750.dp))
        compose.setContent {
            Box(Modifier.size(size.value)) {
                DannyComposeApp(deps = deps, onCloseApplication = {}, persistedWindows = windows)
            }
        }
        compose.waitForIdle()
        val shell = compose.onNodeWithTag("workspace-shell")
        val list = compose.onNodeWithTag("workspace-horizontal-list")
        val canvas = compose.onNodeWithTag("workspace-panel-content-canvas")
        val close = compose.onNodeWithContentDescription("Close application")
        val initialGap = shell.getUnclippedBoundsInRoot().bottom - close.getUnclippedBoundsInRoot().bottom
        compose.onNodeWithTag("DrawBox canvas").assertIsDisplayed()

        // Check the first frame in both directions. The card must not animate toward the new width.
        compose.mainClock.autoAdvance = false
        try {
            for ((dx, dy) in listOf(0 to 17, 17 to 0, 17 to 17)) {
                for (step in (1..10) + (9 downTo 0)) {
                    val target = DpSize((960 - dx * step).dp, (750 - dy * step).dp)
                    compose.runOnIdle { size.value = target }
                    compose.mainClock.advanceTimeByFrame()
                    val bounds = shell.getUnclippedBoundsInRoot()
                    assertEquals(target, DpSize(bounds.right - bounds.left, bounds.bottom - bounds.top))
                    val view = list.getUnclippedBoundsInRoot()
                    val panel = canvas.assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertEquals(view.left + WORKSPACE_PANEL_GAP.dp, panel.left)
                    val trailingGap = if (withNeighbor) WORKSPACE_PANEL_GAP.dp else 0.dp
                    val right = minOf(view.right - WORKSPACE_PANEL_RESIZER_WIDTH.dp - trailingGap, panel.left + preferredWidth.dp)
                    assertEquals(right, panel.right, "Canvas width lagged at $target")
                    assertEquals(view.bottom - WORKSPACE_PANEL_GAP.dp, panel.bottom)
                    assertEquals(initialGap, bounds.bottom - close.assertIsDisplayed().getUnclippedBoundsInRoot().bottom)
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
