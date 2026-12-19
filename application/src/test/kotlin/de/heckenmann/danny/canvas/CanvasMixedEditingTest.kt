/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.canvas.svg.SvgImportService
import de.heckenmann.danny.model.CanvasMindMapAction
import de.heckenmann.danny.model.CanvasMindMapCommand
import de.heckenmann.danny.model.CanvasMindMapNodeInput
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureStyleEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasStackingAction
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasMixedEditingTest {
    private val create = CanvasMindMapCommand(CanvasMindMapAction.CREATE, root = CanvasMindMapNodeInput("Root"))

    @Test
    fun `mind map node colors persist and the complete map moves as one stacking block`() =
        withCanvasService { service, _ ->
            val ordinary = service.drawRect(20.0, 20.0, 80.0, 60.0, "#eeeeee", null)
            val created = service.applyMindMapCommand(create)
            val card = created.figures.first { it.mindMapRole == "node-card" }
            val label = created.figures.first { it.mindMapRole == "node-label" }
            val styled =
                service.applyEdit(
                    CanvasEdit(
                        revision = created.revision,
                        documentId = created.documentId,
                        selection = setOf(card.index, label.index),
                        selectionIds = setOf(card.id, label.id),
                        styleChanges =
                            listOf(
                                CanvasFigureStyleEdit(card.id, color = "#80123456", strokeColor = "#ABCDEF", updateStrokeColor = true),
                                CanvasFigureStyleEdit(label.id, color = "#FEDCBA"),
                            ),
                    ),
                )

            val node =
                styled.mindMaps
                    .single()
                    .nodes
                    .single()
            assertEquals("#80123456", node.style)
            assertEquals("#ABCDEF", node.outlineStyle)
            assertEquals("#FEDCBA", node.labelStyle)

            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = styled.revision,
                        documentId = styled.documentId,
                        selection = setOf(0),
                        selectionIds = setOf(ordinary.figures.single().id),
                        stackingAction = CanvasStackingAction.BRING_TO_FRONT,
                    ),
                )
            assertEquals(ordinary.figures.single().id, moved.figures.last().id)
            val mapIndexes =
                moved.figures.mapIndexedNotNull { index, figure ->
                    index.takeIf {
                        figure.mindMapId == node.id ||
                            figure.mindMapId == styled.mindMaps.single().id
                    }
                }
            assertTrue(mapIndexes.isNotEmpty())
            assertTrue(mapIndexes.last() < moved.figures.lastIndex)
        }

    @Test
    fun `desktop drag of only the label moves the persisted card`() =
        withCanvasService { service, workspace ->
            val map = service.applyMindMapCommand(create)
            val label = map.figures.last()
            val drag = CanvasFigureTransform(label.index, label.x + 15, label.y + 20, label.width, label.height, figureId = label.id)
            service.applyEdit(
                CanvasEdit(map.revision, setOf(label.index), listOf(drag), documentId = map.documentId, selectionIds = setOf(label.id)),
            )
            val restored = InMemoryCanvasService(workspace).snapshot()
            assertEquals(map.figures.first().x + 15, restored.figures.first().x)
            assertEquals(label.y + 20, restored.figures.last().y)
        }

    @Test
    fun `deleting a moved rectangle preserves earlier map`() =
        withCanvasService { service, _ ->
            val map = service.applyMindMapCommand(create)
            val rect = service.drawRect(420.0, 420.0, 40.0, 40.0, "#ff0000", null)
            val moved =
                service.applyEdit(
                    CanvasEdit(
                        rect.revision,
                        setOf(2),
                        listOf(CanvasFigureTransform(2, 450.0, 420.0, 40.0, 40.0, figureId = rect.figures.last().id)),
                        documentId = rect.documentId,
                    ),
                )
            assertEquals(rect.figures.last().id, moved.figures[moved.selectedFigureIndices.single()].id)
            assertEquals(map.figures, service.deleteSelectedFigures().figures)
        }

    @Test
    fun `card resize and label drag persist until map relayout resets position`() =
        withCanvasService { service, workspace ->
            val map = service.applyMindMapCommand(create)
            val card = map.figures.first()
            service.applyEdit(
                CanvasEdit(
                    map.revision,
                    setOf(0),
                    listOf(CanvasFigureTransform(0, card.x, card.y, 220.0, 110.0, figureId = card.id)),
                    documentId = map.documentId,
                ),
            )
            val moved = service.moveFigure(1, 80.0, 40.0)
            val restored = InMemoryCanvasService(workspace).snapshot()
            assertEquals(moved.figures, restored.figures)
            assertEquals(220.0, restored.figures.first().width)
            assertEquals(110.0, restored.figures.first().height)
            assertEquals(-30.0, restored.figures.first().x)
            val reset = service.applyMindMapCommand(CanvasMindMapCommand(CanvasMindMapAction.RELAYOUT, mapId = map.mindMaps.single().id))
            assertEquals(-110.0, reset.figures.first().x)
        }

    @Test
    fun `export includes negative coordinates and curved line extrema`() =
        withCanvasService { service, _ ->
            val map = service.applyMindMapCommand(create)
            val frame = CanvasCaptureLimits.frame(map)
            assertTrue(frame.dx + map.figures.first().x >= 0)
            assertTrue(frame.dy + map.figures.first().y >= 0)
            val line = CanvasFigureSnapshot(0, "line", 100.0, 560.0, 300.0, 0.0, bend = CanvasPoint(0.0, 200.0))
            assertTrue(CanvasCaptureLimits.dimensions(map.copy(figures = listOf(line))).second > 660)
        }

    @Test
    fun `SVG circle outline appears in PNG`() =
        withCanvasService { service, _ ->
            val svg = "<svg viewBox='0 0 100 100'><circle cx='50' cy='50' r='30' fill='none' stroke='red' stroke-width='3'/></svg>"
            service.importFigures(SvgImportService().importSvg(svg, targetWidth = 100.0, targetHeight = 100.0).figures)
            Image.makeFromEncoded(service.captureImage("png").bytes).use { image ->
                Bitmap.makeFromImage(image).use { bitmap -> assertEquals(0xFFFF0000.toInt(), bitmap.getColor(50, 20)) }
            }
        }
}
