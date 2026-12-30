/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.AgentExecutionSnapshot
import de.heckenmann.danny.protocol.LifecycleState
import de.heckenmann.danny.ui.application.ComposePanelServices
import de.heckenmann.danny.ui.workspace.rail.MAX_PANEL_WIDTH
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks action alignment through the real workspace panel headers and scrollbar hosts. */
class ComposeWorkspaceActionLayoutTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `todo and sub-agent actions keep equal panel-relative bounds when resized`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        every { services.agents.list() } returns emptyList()
        every { services.agents.executionSnapshot() } returns AgentExecutionSnapshot(false)
        every { services.todos.list() } returns emptyList()
        every { services.todos.agents() } returns emptyList()
        every { services.lifecycle } returns LifecycleState()
        val windows = mutableStateOf(panels(420))
        val hostHeight = mutableStateOf(600.dp)
        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(1_200.dp, hostHeight.value)) {
                    ComposeSplitWorkspace(
                        windows = windows.value,
                        panelServices = services,
                        onToggleWindow = {},
                        onReorderWindows = {},
                        onResizeWindow = { _, _ -> },
                        minPanelWidth = ComposeWorkspaceWindowBounds.MIN_WIDTH,
                        viewport = ComposeWorkspaceViewport(1_200, 600),
                    )
                }
            }
        }
        // The native host changes before the previous viewport snapshot is replaced.
        val panel = composeTestRule.onNodeWithTag("workspace-panel-content-todos")
        val initial = panel.getUnclippedBoundsInRoot()
        composeTestRule.runOnIdle { hostHeight.value = 480.dp }
        val resized = panel.getUnclippedBoundsInRoot()
        assertEquals(120.dp, initial.bottom - resized.bottom)
        composeTestRule.runOnIdle { hostHeight.value = 600.dp }
        assertEquals(initial.bottom, panel.getUnclippedBoundsInRoot().bottom)
        for (width in listOf(420, ComposeWorkspaceWindowBounds.MIN_WIDTH)) {
            composeTestRule.runOnIdle { windows.value = panels(width) }
            val todo = composeTestRule.onNodeWithTag("workspace-panel-content-todos").getUnclippedBoundsInRoot()
            val agent = composeTestRule.onNodeWithTag("workspace-panel-content-agents").getUnclippedBoundsInRoot()
            val addTodo = composeTestRule.onNodeWithContentDescription("Add todo").getUnclippedBoundsInRoot()
            val addAgent = composeTestRule.onNodeWithContentDescription("Create Expert").getUnclippedBoundsInRoot()
            val stop = composeTestRule.onNodeWithContentDescription("Stop all todos").getUnclippedBoundsInRoot()
            val pause = composeTestRule.onNodeWithContentDescription("Pause all Experts").getUnclippedBoundsInRoot()
            assertEquals(todo.right - addTodo.right, agent.right - addAgent.right)
            assertEquals(addTodo.top - todo.top, addAgent.top - agent.top)
            assertEquals(addTodo.right - addTodo.left, addAgent.right - addAgent.left)
            assertEquals(addTodo.bottom - addTodo.top, addAgent.bottom - addAgent.top)
            assertEquals(addTodo.left - stop.right, addAgent.left - pause.right)
            assertEquals(stop.top - todo.top, pause.top - agent.top)
        }
    }

    @Test
    fun `about fits large tabs once and respects manual and wider workspace widths`() {
        val services = mockk<ComposePanelServices>(relaxed = true)
        every { services.applicationInformation.current() } throws IllegalStateException("offline")
        val minimum = ComposeWorkspaceWindowBounds.MIN_WIDTH
        val width = mutableStateOf(minimum)
        val wideSession = mutableStateOf(false)
        val requests = mutableListOf<Int>()
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                MaterialTheme {
                    key(wideSession.value) {
                        val bounds = ComposeWorkspaceWindowBounds(0, 0, width.value, 600)
                        ComposeSplitWorkspace(
                            windows = listOf(ComposeWorkspaceWindow("about", "about", "About", "", bounds)),
                            panelServices = services,
                            onToggleWindow = {},
                            onReorderWindows = {},
                            onResizeWindow = { id, next ->
                                assertEquals("about", id)
                                requests += next
                                width.value = next
                            },
                            minPanelWidth = minimum,
                            viewport = ComposeWorkspaceViewport(1_200, 600),
                        )
                    }
                }
            }
        }
        composeTestRule.waitUntil(5_000) { width.value > minimum }
        composeTestRule.onNodeWithText("Open-source licenses").assertIsDisplayed()
        composeTestRule.runOnIdle {
            assertTrue(requests.single() in (minimum + 1)..MAX_PANEL_WIDTH)
            width.value = minimum
        }
        composeTestRule.runOnIdle {
            assertEquals(minimum, width.value)
            wideSession.value = true
            width.value = 900
        }
        composeTestRule.onNodeWithText("Overview").assertIsDisplayed()
        composeTestRule.runOnIdle {
            assertEquals(900, width.value)
            assertEquals(1, requests.size)
        }
    }

    private fun panels(width: Int): List<ComposeWorkspaceWindow> =
        listOf(
            ComposeWorkspaceWindow(
                id = "todos",
                icon = "todos",
                title = "Todos",
                subtitle = "DB-backed task management",
                bounds = ComposeWorkspaceWindowBounds(0, 0, width, 600),
            ),
            ComposeWorkspaceWindow(
                id = "agents",
                icon = "agents",
                title = "Experts",
                subtitle = "Worker creation and live job counts",
                bounds = ComposeWorkspaceWindowBounds(0, 0, width, 600),
            ),
        )
}
