/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.LayoutWindowState
import de.heckenmann.danny.protocol.ModelDetails
import de.heckenmann.danny.protocol.ProviderAdapter
import de.heckenmann.danny.protocol.ProviderModel
import de.heckenmann.danny.protocol.ProviderProfile
import de.heckenmann.danny.ui.CompletionIdlingResource
import de.heckenmann.danny.ui.awaitCompletion
import io.mockk.every
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies that the ready workspace composes every panel through protocol ports. */
class DannyComposeAppProtocolTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `workspace renders all persisted panels without application imports`() {
        val port = composeProtocolTestPort()
        val allPanels =
            listOf("chat", "todos", "files", "agents", "settings", "canvas", "directories", "tables", "about").mapIndexed { index, id ->
                LayoutWindowState(id = id, order = index, visible = true, preferredWidth = 360.0)
            }

        composeTestRule.setContent {
            MaterialTheme {
                DannyComposeApp(
                    deps = ComposeApplicationDependencies(port),
                    onCloseApplication = {},
                    persistedWindows = allPanels,
                )
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(2, composeTestRule.onAllNodesWithText("Conversation").fetchSemanticsNodes().size)
        assertEquals(2, composeTestRule.onAllNodesWithText("Todos").fetchSemanticsNodes().size)
        assertTrue(composeTestRule.onAllNodesWithText("Files").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Experts").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Canvas").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Directory access").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Tables").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("About").fetchSemanticsNodes().isNotEmpty())
        val shellBounds = composeTestRule.onNodeWithTag("workspace-shell").getUnclippedBoundsInRoot()
        val contentBounds = composeTestRule.onNodeWithTag("workspace-content-slot").getUnclippedBoundsInRoot()
        assertTrue(contentBounds.left > shellBounds.left)
        assertEquals(shellBounds.right, contentBounds.right)
    }

    @Test
    fun `control eight opens Tables without opening Directory access`() {
        val port = composeProtocolTestPort()
        val tableBody = composeTestRule.onNodeWithText("Create a table or open one already in the workspace.")
        composeTestRule.setContent {
            MaterialTheme {
                DannyComposeApp(
                    deps = ComposeApplicationDependencies(port),
                    onCloseApplication = {},
                    persistedWindows = listOf(LayoutWindowState(id = "tables", order = 0, visible = false)),
                )
            }
        }

        // Exercise the real key listener instead of only testing its routing table.
        tableBody.assertDoesNotExist()
        composeTestRule.onNodeWithTag("workspace-shell").performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Eight) }
        }
        composeTestRule.waitForIdle()
        tableBody.assertExists()
        composeTestRule.onNodeWithText("Grant directory access").assertDoesNotExist()
    }

    @Test
    fun `a narrow workspace collapses rail labels before they can consume the panel viewport`() {
        val port = composeProtocolTestPort()
        val panels = listOf(LayoutWindowState(id = "chat", order = 0, visible = true, preferredWidth = 480.0))
        composeTestRule.setContent {
            Box(Modifier.size(246.dp, 420.dp)) {
                DannyComposeApp(
                    deps = ComposeApplicationDependencies(port),
                    onCloseApplication = {},
                    persistedWindows = panels,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Toggle Conversation").assertIsDisplayed()
        val body = composeTestRule.onNodeWithTag("workspace-content-slot").getUnclippedBoundsInRoot()
        assertTrue(body.right - body.left >= 160.dp)
        composeTestRule.onNodeWithTag("workspace-horizontal-scrollbar").assertIsDisplayed()
    }

    @Test
    fun `all workspace panels expose a body control while scrolling across a compact workspace`() {
        val actions =
            linkedMapOf(
                "chat" to "Clear conversation",
                "todos" to "Add todo",
                "files" to "Create folder in current folder",
                "agents" to "Create Expert",
                "settings" to "UI scale",
                "canvas" to "Drawing mode: Select",
                "skills" to "Create skill",
                "directories" to "Grant directory access",
                "tables" to "Create a table or open one already in the workspace.",
                "about" to "Overview",
            )
        val port = composeProtocolTestPort()
        val panels = actions.keys.mapIndexed { index, id -> LayoutWindowState(id, order = index, visible = true, preferredWidth = 280.0) }
        composeTestRule.setContent {
            Box(Modifier.size(440.dp, 380.dp)) {
                DannyComposeApp(
                    deps = ComposeApplicationDependencies(port),
                    onCloseApplication = {},
                    persistedWindows = panels,
                )
            }
        }

        val horizontalList =
            composeTestRule.onNode(
                hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange),
            )
        for ((index, entry) in actions.entries.withIndex()) {
            horizontalList.performScrollToIndex(index)
            val (panel, action) = entry
            if (panel in listOf("settings", "directories", "tables", "about")) {
                composeTestRule.onNodeWithText(action).performScrollTo().assertIsDisplayed()
            } else {
                composeTestRule.onNodeWithContentDescription(action).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test
    fun `fit saves only the chosen panel width and a recreated workspace restores it`() {
        val port = composeProtocolTestPort()
        val initial =
            listOf(LayoutWindowState("chat", preferredWidth = 320.0), LayoutWindowState("todos", order = 1, preferredWidth = 300.0))
        val saved = AtomicReference<List<LayoutWindowState>>(initial)
        val layout = port.layout
        every { layout.applyWindowStates(any(), false) } answers { saved.set(firstArg()) }
        val restored = mutableStateOf<List<LayoutWindowState>?>(null)
        composeTestRule.setContent {
            MaterialTheme {
                Box(Modifier.size(900.dp, 600.dp)) {
                    key(restored.value != null) {
                        DannyComposeApp(ComposeApplicationDependencies(port), {}, restored.value ?: initial)
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Fit Conversation panel to workspace width").performClick()
        composeTestRule.waitUntil(10_000) { saved.get().first { it.id == "chat" }.preferredWidth > 320.0 }
        val panel = composeTestRule.onNodeWithTag("workspace-panel-content-chat")
        val fittedWidth = panel.getUnclippedBoundsInRoot().let { it.right - it.left }
        val persisted = saved.get()
        assertEquals(300.0, persisted.first { it.id == "todos" }.preferredWidth)

        composeTestRule.runOnIdle { restored.value = persisted }
        assertEquals(fittedWidth, panel.getUnclippedBoundsInRoot().let { it.right - it.left })
    }

    @Test
    fun `workspace loads the active model context limit for capability warnings`() {
        val modelDetailsLoaded = CompletionIdlingResource("active model details")
        val port =
            composeProtocolTestPort(
                activeProvider =
                    ProviderProfile(
                        id = "ollama",
                        name = "Ollama",
                        adapter = ProviderAdapter.OLLAMA,
                        baseUrl = "http://localhost:11434",
                        models = listOf(ProviderModel("llama")),
                    ),
                modelDetails = ModelDetails(model = "llama", modifiedAt = "now", contextLimit = 2048),
                onModelDetails = modelDetailsLoaded::complete,
            )

        composeTestRule.awaitCompletion(modelDetailsLoaded) {
            composeTestRule.setContent {
                MaterialTheme {
                    DannyComposeApp(
                        deps = ComposeApplicationDependencies(port),
                        onCloseApplication = {},
                        persistedWindows = emptyList(),
                    )
                }
            }
        }
        assertTrue(composeTestRule.onAllNodesWithText("Context 2048").fetchSemanticsNodes().isNotEmpty())
    }
}
