/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.model.CanvasMindMap
import de.heckenmann.danny.model.CanvasMindMapNode
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasChangeActor
import de.heckenmann.danny.protocol.CanvasChangeRecord
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class CanvasPanelAsyncTest {
    @Test
    fun `model changes are announced and locate selects surviving stable IDs`() {
        val canvas = mockk<CanvasPort>(relaxed = true)
        val activity = mockk<ActivityPort>(relaxed = true)
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val session = AtomicReference<CanvasPanelSession>()
        val figure = CanvasFigureSnapshot(0, "rectangle", 10.0, 20.0, 30.0, 40.0, id = "stable-card")
        val state = AtomicReference(CanvasSnapshot(1, 100, true, figures = listOf(figure), documentId = "doc"))
        every { canvas.snapshot() } answers { state.get() }
        every { canvas.selectFigures(setOf(0)) } answers {
            state.get().copy(selectedFigureIndices = setOf(0)).also(state::set)
        }

        compose.setContent {
            MaterialTheme {
                val current = rememberCanvasPanelSession(canvas, activity)
                session.set(current)
                CanvasPanel(canvas, workspace, ComposeModalRequester { }, activity, current)
            }
        }
        compose.waitUntil(5_000) { session.get()?.snapshot?.documentId == "doc" }

        state.set(
            state.get().copy(
                revision = 1,
                latestChange =
                    CanvasChangeRecord(
                        "doc",
                        1,
                        1,
                        CanvasChangeActor.MODEL,
                        "drawRect",
                        listOf("stable-card"),
                        listOf("stable-card"),
                    ),
            ),
        )
        compose.runOnIdle { session.get().refresh() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Model drawRect: 1 layer(s) changed").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Locate changes").performClick()
        compose.waitUntil(5_000) { session.get().snapshot?.selectedFigureIndices == setOf(0) }
        verify(exactly = 1) { canvas.selectFigures(setOf(0)) }
    }

    @Test
    fun `initial canvas snapshot announces the latest model change`() {
        val canvas = mockk<CanvasPort>(relaxed = true)
        val activity = mockk<ActivityPort>(relaxed = true)
        val workspace = mockk<WorkspaceFilePort>(relaxed = true)
        val figure = CanvasFigureSnapshot(0, "rectangle", 10.0, 20.0, 30.0, 40.0, id = "stable-card")
        every { canvas.snapshot() } returns
            CanvasSnapshot(
                1,
                100,
                true,
                figures = listOf(figure),
                documentId = "doc",
                latestChange =
                    CanvasChangeRecord(
                        "doc",
                        1,
                        1,
                        CanvasChangeActor.MODEL,
                        "drawRect",
                        listOf("stable-card"),
                        listOf("stable-card"),
                    ),
            )

        compose.setContent {
            MaterialTheme {
                val session = rememberCanvasPanelSession(canvas, activity)
                CanvasPanel(canvas, workspace, ComposeModalRequester { }, activity, session)
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Model drawRect: 1 layer(s) changed").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Locate changes").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `desktop reports applied model sequence and later user camera changes off the UI thread`() {
        val canvas = mockk<CanvasPort>()
        val activity = mockk<ActivityPort>(relaxed = true)
        val workspace = mockk<WorkspaceFilePort>()
        val session = AtomicReference<CanvasPanelSession>()
        val last = AtomicReference<de.heckenmann.danny.protocol.CanvasViewState>()
        val reporter = AtomicReference<Thread>()
        val panelVisible = mutableStateOf(true)
        every { canvas.snapshot() } returns
            CanvasSnapshot(
                0,
                100,
                true,
                figures = emptyList(),
                viewGeneration = 3,
                viewRequests =
                    listOf(
                        de.heckenmann.danny.protocol
                            .CanvasViewRequest(1, "hideGrid", 0.0, 0.0),
                    ),
            )
        every { canvas.reportView(any()) } answers {
            reporter.set(Thread.currentThread())
            last.set(firstArg())
            true
        }
        compose.setContent {
            MaterialTheme {
                val current = rememberCanvasPanelSession(canvas, activity)
                session.set(current)
                if (panelVisible.value) CanvasPanel(canvas, workspace, ComposeModalRequester { }, activity, current)
            }
        }
        compose.waitUntil(5000) { last.get()?.appliedSequence == 1L }
        assertTrue(last.get().surfaceWidth > 0)
        assertTrue(last.get().surfaceHeight > 0)
        assertEquals(true, last.get().visible)
        compose.runOnIdle {
            assertNotSame(Thread.currentThread(), reporter.get())
            assertEquals(false, last.get().gridVisible)
            session.get().toggleGrid()
            session.get().editor.zoomBy(1.25f)
        }
        compose.waitUntil(5000) { last.get().gridVisible && last.get().scale == 1.25f }
        assertEquals(3L, last.get().generation)
        compose.runOnIdle { panelVisible.value = false }
        compose.waitUntil(5000) { last.get().visible == false }
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `mind map fits after projection and shrinking the canvas preserves its center`() {
        val canvas = mockk<CanvasPort>()
        val activity = mockk<ActivityPort>(relaxed = true)
        val workspace = mockk<WorkspaceFilePort>()
        val width = mutableStateOf(600)
        val node = CanvasMindMapNode("root", "Topic")
        val rectangle = CanvasFigureSnapshot(0, "rectangle", -200.0, -30.0, 400.0, 60.0)
        every { canvas.snapshot() } returns
            CanvasSnapshot(
                1,
                100,
                true,
                figures = listOf(rectangle),
                revision = 3,
                mindMaps = listOf(CanvasMindMap("map", "root", listOf(node))),
            )
        val current = AtomicReference<DrawBoxGestures>()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(width.value.dp, 400.dp)) {
                    val session = rememberCanvasPanelSession(canvas, activity)
                    current.set(session.editor)
                    CanvasPanel(canvas, workspace, ComposeModalRequester { }, activity, session)
                }
            }
        }
        compose.waitUntil(5000) {
            current
                .get()
                ?.state
                ?.viewport
                ?.offset
                ?.x
                ?.let { it > 0f } == true
        }
        val editor = current.get()
        val previous = editor.viewportSize.width
        compose.runOnIdle { width.value = 320 }
        compose.waitUntil(5000) {
            val size = editor.viewportSize
            size.width < previous && editor.state.viewport.worldToScreen(Offset.Zero) == Offset(size.width / 2f, size.height / 2f)
        }
        val compactScale = editor.state.viewport.scale
        compose.runOnIdle { width.value = 600 }
        compose.waitUntil(5000) { editor.state.viewport.scale > compactScale }
        compose.runOnIdle { editor.zoomBy(0.5f) }
        val manualScale = editor.state.viewport.scale
        compose.runOnIdle { width.value = 680 }
        compose.waitForIdle()
        assertEquals(manualScale, editor.state.viewport.scale)
        assertEquals(3L, editor.revision)
    }

    @Test
    fun `blocked image reads leave canvas interactive and recomposition does not reread the file`() {
        val requested = CountDownLatch(1)
        val release = CountDownLatch(1)
        val readThread = AtomicReference<Thread>()
        val uiThread = AtomicReference<Thread>()
        val canvas = mockk<CanvasPort>()
        every { canvas.snapshot() } returns
            CanvasSnapshot(
                1,
                100,
                true,
                figures = listOf(CanvasFigureSnapshot(0, "image", 10.0, 10.0, 80.0, 60.0, content = "imports/slow.png")),
            )
        val workspace =
            slowCanvasImageWorkspace {
                readThread.set(Thread.currentThread())
                requested.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                byteArrayOf()
            }

        try {
            compose.setContent {
                MaterialTheme { CanvasPanel(canvas, workspace, ComposeModalRequester { }, mockk(relaxed = true)) }
            }
            compose.waitUntil(5_000) { requested.count == 0L }
            compose.runOnIdle { uiThread.set(Thread.currentThread()) }

            compose.onNodeWithContentDescription("Pan mode").performClick().assertIsSelected()

            assertNotSame(uiThread.get(), readThread.get())
        } finally {
            release.countDown()
        }

        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pan mode").assertIsSelected()
        verify(exactly = 1) { workspace.readFileRange("slow-ticket", 0, 1) }
        // Compose idleness does not synchronize with the background read-ticket cleanup.
        verify(timeout = 5_000, exactly = 1) { workspace.closeFileRead("slow-ticket") }
    }

    @Test
    fun `canvas mutations remain ordered while the first operation is blocked`() {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val calls = mutableListOf<String>()
        val canvas = mockk<CanvasPort>()
        every { canvas.snapshot() } returns CanvasSnapshot(0, 100, true, figures = emptyList())
        every { canvas.drawRect(1.0, 2.0, 3.0, 4.0, "#fff", null) } answers {
            synchronized(calls) { calls += "rectangle" }
            firstStarted.countDown()
            check(releaseFirst.await(10, TimeUnit.SECONDS))
            CanvasSnapshot(1, 100, true, figures = emptyList())
        }
        every { canvas.drawCircle(5.0, 6.0, 7.0, "#000") } answers {
            synchronized(calls) { calls += "circle" }
            CanvasSnapshot(2, 100, true, figures = emptyList())
        }
        val activity = mockk<ActivityPort>(relaxed = true)
        var session: CanvasPanelSession? = null

        try {
            compose.setContent {
                MaterialTheme {
                    val current = rememberCanvasPanelSession(canvas, activity)
                    session = current
                    CanvasPanel(canvas, mockk(), ComposeModalRequester { }, activity, current)
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Figures: 0").fetchSemanticsNodes().isNotEmpty()
            }
            compose.runOnIdle {
                val current = assertNotNull(session)
                current.mutate { canvas.drawRect(1.0, 2.0, 3.0, 4.0, "#fff", null) }
                current.mutate { canvas.drawCircle(5.0, 6.0, 7.0, "#000") }
            }
            compose.waitUntil(5_000) { firstStarted.count == 0L }

            assertEquals(listOf("rectangle"), synchronized(calls) { calls.toList() })
        } finally {
            releaseFirst.countDown()
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Figures: 2").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("rectangle", "circle"), synchronized(calls) { calls.toList() })
    }
}
