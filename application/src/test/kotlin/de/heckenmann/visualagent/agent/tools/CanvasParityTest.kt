package de.heckenmann.visualagent.agent.tools

import de.heckenmann.visualagent.agent.tools.canvas.CanvasTool
import de.heckenmann.visualagent.canvas.withCanvasService
import de.heckenmann.visualagent.server.SpringCanvasPort
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasParityTest {
    @Test
    fun `model shares revisioned edits history and managed PNG export with desktop`() =
        withCanvasService { service, workspace ->
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace))
            val desktop = SpringCanvasPort(service)
            desktop.drawRect(20.0, 30.0, 50.0, 60.0, "#ff0000", null)
            val figure = desktop.snapshot().figures.single()
            val edit =
                """{"action":"applyEdit","edit":{"revision":1,"documentId":"${desktop.snapshot().documentId}","selectionIds":["${figure.id}"],"transforms":[
                    {"figureId":"${figure.id}","x":40,"y":50,"width":50,"height":60,"rotation":45}]}}"""
            assertTrue(tool.execute(edit).success)
            assertFalse(tool.execute(edit).success)
            assertEquals(
                45.0,
                desktop
                    .snapshot()
                    .figures
                    .single()
                    .rotation,
            )
            assertTrue(tool.execute("""{"action":"undo"}""").success)
            assertEquals(
                0.0,
                desktop
                    .snapshot()
                    .figures
                    .single()
                    .rotation,
            )
            assertTrue(tool.execute("""{"action":"redo"}""").success)
            assertEquals(
                45.0,
                desktop
                    .snapshot()
                    .figures
                    .single()
                    .rotation,
            )
            assertTrue(tool.execute("""{"action":"exportPng","name":"drawing"}""").success)
            assertEquals("image/png", workspace.requireFile(null, "canvas/drawing.png").mimeType)
        }

    @Test
    fun `ordered view requests leave document revision and history alone`() =
        withCanvasService { service, workspace ->
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace))
            val actions =
                listOf("zoomIn", "zoomOut", "fitDrawing", "resetView", "showGrid", "hideGrid", "selectMode", "penMode", "panMode", "panBy")
            actions.forEach { action ->
                assertTrue(tool.execute("""{"action":"$action","deltaX":10,"deltaY":20}""").success)
            }
            val snapshot = SpringCanvasPort(service).snapshot()
            assertEquals(actions, snapshot.viewRequests.map { it.action })
            assertEquals(10.0, snapshot.viewRequests.last().deltaX)
            assertEquals(0L, snapshot.revision)
            assertFalse(snapshot.canUndo)
        }

    @Test
    fun `desktop confirms view without replay or document mutation and opening rejects stale reports`() =
        withCanvasService { service, workspace ->
            val desktop = SpringCanvasPort(service)
            val adapter = CanvasToolPortAdapter(service, FakeConversationStore(), workspace)
            val file = service.saveDocument("next")
            service.requestView("zoomIn", 0.0, 0.0)
            val pending = service.requestView("panBy", 1.0, 2.0)
            val view =
                de.heckenmann.visualagent.protocol
                    .CanvasViewState(pending.viewGeneration, 1, 1.25f, 4f, 5f, false, "PAN")
            assertTrue(desktop.reportView(view))
            val current = desktop.snapshot()
            assertEquals(125, current.zoomPercent)
            assertFalse(current.gridVisible)
            assertEquals(view, current.appliedView)
            assertEquals(listOf("panBy"), current.viewRequests.map { it.action })
            assertEquals(pending.revision, current.revision)
            assertTrue(adapter.snapshot().contains("\"offsetX\": 4.0"))
            assertFalse(desktop.reportView(view.copy(appliedSequence = 0)))
            val opened = desktop.openDocument(file.id, null)
            assertTrue(opened.viewRequests.isEmpty())
            assertEquals(null, opened.appliedView)
            assertFalse(desktop.reportView(view))
            assertEquals(100, desktop.snapshot().zoomPercent)
        }
}
