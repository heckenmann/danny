/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.workspace.interaction.workspaceEdgeScrollModifier
import de.heckenmann.danny.ui.workspace.rail.ComposeRail
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Resizing should avoid idle work while still reflecting changed panel labels and text settings. */
class WorkspaceResizeInteractionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `idle edge tracking does not recompose its host when the viewport is resized`() {
        var width by mutableStateOf(480)
        var height by mutableStateOf(240)
        val state = LazyListState()
        var compositions = 0
        compose.setContent {
            val edge = workspaceEdgeScrollModifier(state, true, emptyList(), interactionBlocked = false) { false }
            SideEffect { compositions++ }
            Box(
                Modifier
                    .layout { measurable, _ ->
                        // Only the layout pass reads the new dimensions, just as a resizing parent would.
                        val child = measurable.measure(Constraints.fixed(width, height))
                        layout(child.width, child.height) { child.place(0, 0) }
                    }.then(edge)
                    .testTag("workspace-viewport"),
            )
        }
        val initial = compose.runOnIdle { compositions }
        compose.runOnIdle { height = 190 }
        assertEquals(
            190,
            compose
                .onNodeWithTag("workspace-viewport")
                .fetchSemanticsNode()
                .size.height,
        )
        compose.runOnIdle { width = 400 }
        assertEquals(
            400,
            compose
                .onNodeWithTag("workspace-viewport")
                .fetchSemanticsNode()
                .size.width,
        )
        compose.runOnIdle { assertEquals(initial, compositions) }
    }

    @Test
    fun `rail width follows label and scale changes after resizing`() {
        val template = defaultWindows().first()
        val title = mutableStateOf("Files")
        val scale = mutableStateOf(1f)
        val rtl = mutableStateOf(false)
        val count = mutableStateOf(0)
        val available = mutableStateOf(1000.dp)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(density.density, scale.value),
            ) {
                MaterialTheme {
                    ComposeRail(
                        windows =
                            List(count.value) { index ->
                                template.copy(
                                    id = "item$index",
                                    title =
                                        if (index ==
                                            0
                                        ) {
                                            title.value
                                        } else {
                                            "Panel $index"
                                        },
                                )
                            },
                        onToggleWindow = {},
                        onReorderWindows = {},
                        onPanelWidthChanged = { _, _ -> },
                        onCloseApplication = {},
                        modalRequester = ComposeModalRequester { },
                        workAreaWidth = available.value,
                    )
                }
            }
        }

        // The global actions determine the minimum width even without panel titles.
        fun width() = compose.onNodeWithContentDescription("Close application").getUnclippedBoundsInRoot().let { it.right - it.left }
        val minimum = width()
        compose.runOnIdle { count.value = 10 }
        assertEquals(minimum, width())
        compose.runOnIdle { title.value = "A much wider workspace panel label" }
        val wide = width()
        assertTrue(wide > minimum)
        compose.runOnIdle { available.value = 200.dp }
        assertTrue(width() < minimum)
        compose.runOnIdle { available.value = 1100.dp }
        assertEquals(wide, width())
        compose.runOnIdle { rtl.value = true }
        assertEquals(wide, width())
        compose.runOnIdle { rtl.value = false }
        compose.runOnIdle { scale.value = 1.4f }
        assertTrue(width() > wide)
        compose.runOnIdle {
            title.value = "Files"
            scale.value = 1f
        }
        assertEquals(minimum, width())
    }
}
