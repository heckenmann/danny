package de.heckenmann.visualagent.canvas

import de.heckenmann.visualagent.model.CanvasMindMapAction
import de.heckenmann.visualagent.model.CanvasMindMapCommand
import de.heckenmann.visualagent.model.CanvasMindMapNodeInput
import de.heckenmann.visualagent.protocol.CanvasEdit
import de.heckenmann.visualagent.protocol.CanvasLayerMove
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CanvasMindMapLayerMoveTest {
    @Test
    fun `layer move keeps all figures in the mind map grouped`() =
        withCanvasService { service, _ ->
            val created =
                service.applyMindMapCommand(
                    CanvasMindMapCommand(
                        CanvasMindMapAction.CREATE,
                        root = CanvasMindMapNodeInput("Root", children = listOf(CanvasMindMapNodeInput("Child"))),
                    ),
                )
            val map = created.mindMaps.single()
            val mapFigures = created.figures.filter { it.mindMapId == map.id }.map { it.id }
            val withShape = service.drawRect(400.0, 0.0, 30.0, 30.0, "#111111", null)
            val shape = withShape.figures.last()

            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = withShape.revision,
                        documentId = withShape.documentId,
                        selectionIds = setOf(mapFigures.first()),
                        layerMove = CanvasLayerMove(beforeFigureId = shape.id),
                    ),
                )

            assertEquals(listOf(shape.id) + mapFigures, moved.figures.map { it.id })
            assertEquals(
                setOf(map.id),
                moved.figures
                    .takeLast(mapFigures.size)
                    .mapNotNull { it.mindMapId }
                    .toSet(),
            )
        }
}
