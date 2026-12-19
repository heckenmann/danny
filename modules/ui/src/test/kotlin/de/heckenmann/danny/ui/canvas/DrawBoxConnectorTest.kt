/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasPoint
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import io.ak1.drawbox.domain.model.Element
import io.ak1.drawbox.domain.model.Mode
import io.ak1.drawbox.domain.model.ShapeType
import io.ak1.drawbox.domain.model.StrokeStyle
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrawBoxConnectorTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `connector gesture commits both endpoint coordinates against its document revision`() {
        val connectors = mutableListOf<CanvasConnectorEdit>()
        val snapshot =
            CanvasSnapshot(
                figureCount = 2,
                zoomPercent = 100,
                gridVisible = true,
                figures =
                    listOf(
                        CanvasFigureSnapshot(0, "rectangle", 50.0, 50.0, 60.0, 40.0, id = "shape-a"),
                        CanvasFigureSnapshot(1, "rectangle", 170.0, 50.0, 60.0, 40.0, id = "shape-b"),
                    ),
                revision = 6,
                documentId = "doc-6",
            )
        show(snapshot, Mode.ARROW, { error("Unexpected edit") }, connectors::add) { _, _, _ -> error("Unexpected stroke") }

        compose.onNodeWithTag("DrawBox canvas").performTouchInput {
            down(Offset(80f, 70f))
            moveTo(Offset(200f, 70f))
            up()
        }

        compose.runOnIdle {
            val edit = connectors.single()
            assertEquals(snapshot.revision, edit.revision)
            assertEquals("doc-6", edit.documentId)
            assertEquals("CREATE", edit.action.name)
            assertTrue(edit.start != null && edit.end != null)
        }
    }

    @Test
    fun `bound connector maps stable target IDs and stroke style into DrawBox`() {
        val connector =
            CanvasFigureSnapshot(
                index = 3,
                type = "arrow",
                x = 30.0,
                y = 40.0,
                width = 120.0,
                height = 40.0,
                color = "#ff0000",
                strokeWidth = 2.5,
                points = listOf(CanvasPoint(0.0, 20.0), CanvasPoint(120.0, 20.0)),
                startBinding = "start-shape",
                endBinding = "end-shape",
                strokeStyle = "dotted",
            )

        val element = connector.toDrawBox(null, lightColorScheme(), mapOf("start-shape" to 1, "end-shape" to 4)) as Element.Shape
        val transform = element.toCanvasTransform()

        assertEquals(ShapeType.ARROW, element.shapeType)
        assertEquals("1", element.startBinding)
        assertEquals("4", element.endBinding)
        assertEquals(StrokeStyle.DOTTED, element.strokeStyle)
        assertTrue(transform.updateBindings)
        assertEquals("1", transform.startBinding)
        assertEquals("4", transform.endBinding)
    }

    private fun show(
        snapshot: CanvasSnapshot,
        mode: Mode,
        onEdit: (CanvasEdit) -> Unit,
        onConnector: (CanvasConnectorEdit) -> Unit,
        onStroke: (List<CanvasPoint>, Float, Long) -> Unit,
    ) {
        val workspace = mockk<WorkspaceFilePort>()
        compose.setContent {
            MaterialTheme {
                CanvasSurface(snapshot, workspace, mode, true, onEdit, onStroke, Modifier.size(260.dp, 240.dp), onConnector = onConnector)
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("DrawBox canvas")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
