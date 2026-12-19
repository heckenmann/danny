/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureNameEdit
import de.heckenmann.danny.protocol.CanvasFigureStyleEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasLayerMove
import de.heckenmann.danny.protocol.CanvasStackingAction
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasEditHistoryTest {
    private fun CanvasSnapshot.editName(
        id: String,
        name: String?,
    ): CanvasEdit = CanvasEdit(revision = revision, documentId = documentId, nameChanges = listOf(CanvasFigureNameEdit(id, name)))

    @Test
    fun `layer names are revision checked undoable and persist without changing figure content`() =
        withCanvasService { service, _ ->
            val initial = service.drawText("Original text", 10.0, 20.0, "#111111")
            val figure = initial.figures.single()
            val renamed =
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        nameChanges = listOf(CanvasFigureNameEdit(figure.id, "Header")),
                    ),
                )

            assertEquals("Header", renamed.figures.single().displayName)
            assertEquals(figure.content, renamed.figures.single().content)
            assertEquals(
                null,
                service
                    .undo()
                    .figures
                    .single()
                    .displayName,
            )
            assertEquals(
                "Header",
                service
                    .redo()
                    .figures
                    .single()
                    .displayName,
            )
            val saved = service.saveDocument("named-layer")
            assertEquals(
                "Header",
                service
                    .openDocument(saved.id, null)
                    .figures
                    .single()
                    .displayName,
            )
            val clear = service.snapshot()
            assertEquals(
                null,
                service
                    .applyEdit(clear.editName(figure.id, null))
                    .figures
                    .single()
                    .displayName,
            )
        }

    @Test
    fun `stale and no-op layer name edits do not create history`() =
        withCanvasService { service, _ ->
            val initial = service.drawRect(0.0, 0.0, 20.0, 20.0, "#111111", null)
            val figure = initial.figures.single()
            val noOp = service.applyEdit(initial.editName(figure.id, null))
            assertEquals(initial.revision, noOp.revision)
            assertEquals(initial.canUndo, noOp.canUndo)

            val newer = service.applyEdit(initial.editName(figure.id, "Fresh"))
            assertFailsWith<CanvasOperationException> { service.applyEdit(initial.editName(figure.id, "Stale")) }
            assertEquals(
                "Fresh",
                service
                    .snapshot()
                    .figures
                    .single()
                    .displayName,
            )
            assertTrue(newer.canUndo)
        }

    @Test
    fun `layer move is revision checked undoable and persists through document reopen`() =
        withCanvasService { service, _ ->
            val initial =
                (0 until 4).map { index -> service.drawRect(index * 20.0, 0.0, 30.0, 30.0, "#$index$index$index", null) }.last()
            val ids = initial.figures.map { it.id }
            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selectionIds = setOf(ids[0], ids[1]),
                        layerMove = CanvasLayerMove(beforeFigureId = ids[3]),
                    ),
                )

            assertEquals(listOf(ids[2], ids[3], ids[0], ids[1]), moved.figures.map { it.id })
            assertEquals(setOf(2, 3), moved.selectedFigureIndices)
            val saved = service.saveDocument("reordered-layers")
            assertEquals(moved.figures.map { it.id }, service.openDocument(saved.id, null).figures.map { it.id })
            assertEquals(moved.figures.map { it.id }, service.undo().figures.map { it.id })
            assertEquals(ids, service.undo().figures.map { it.id })
            assertEquals(moved.figures.map { it.id }, service.redo().figures.map { it.id })
        }

    @Test
    fun `no-op and stale layer moves do not create or redirect history`() =
        withCanvasService { service, _ ->
            val initial = service.drawRect(0.0, 0.0, 20.0, 20.0, "#111", null)
            val first = initial.figures.single().id
            val noOp =
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selectionIds = setOf(first),
                        layerMove = CanvasLayerMove(),
                    ),
                )
            assertEquals(initial.revision, noOp.revision)
            assertEquals(initial.canUndo, noOp.canUndo)

            val next = service.drawRect(40.0, 0.0, 20.0, 20.0, "#222", null)
            val second = next.figures.last().id
            assertFailsWith<CanvasOperationException> {
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selectionIds = setOf(first),
                        layerMove = CanvasLayerMove(beforeFigureId = second),
                    ),
                )
            }
            assertEquals(next.figures.map { it.id }, service.snapshot().figures.map { it.id })
            assertTrue(service.snapshot().canUndo)
        }

    @Test
    fun `layer move preserves the relative order of a discontiguous selection`() =
        withCanvasService { service, _ ->
            val initial =
                (0 until 5).map { index -> service.drawRect(index * 20.0, 0.0, 30.0, 30.0, "#$index$index$index", null) }.last()
            val ids = initial.figures.map { it.id }

            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selectionIds = setOf(ids[0], ids[2]),
                        layerMove = CanvasLayerMove(beforeFigureId = ids[4]),
                    ),
                )

            assertEquals(listOf(ids[1], ids[3], ids[4], ids[0], ids[2]), moved.figures.map { it.id })
        }

    @Test
    fun `multi-selection order remains stable and stale stacking edits are rejected`() =
        withCanvasService { service, _ ->
            val initial =
                (0 until 4)
                    .map { index ->
                        service.drawRect(index * 20.0, 0.0, 30.0, 30.0, "#${index}${index}$index", null)
                    }.last()
            val ids = initial.figures.map { it.id }
            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selection = setOf(0, 2),
                        selectionIds = setOf(ids[0], ids[2]),
                        stackingAction = CanvasStackingAction.BRING_FORWARD,
                    ),
                )
            assertEquals(listOf(ids[1], ids[0], ids[3], ids[2]), moved.figures.map { it.id })
            assertEquals(setOf(1, 3), moved.selectedFigureIndices)

            assertFailsWith<CanvasOperationException> {
                service.applyEdit(
                    CanvasEdit(
                        revision = initial.revision,
                        documentId = initial.documentId,
                        selectionIds = setOf(ids[0]),
                        stackingAction = CanvasStackingAction.SEND_TO_BACK,
                    ),
                )
            }
            assertEquals(listOf(ids[1], ids[0], ids[3], ids[2]), service.snapshot().figures.map { it.id })
        }

    @Test
    fun `style and stacking edits are atomic undoable and persist across document reopen`() =
        withCanvasService { service, _ ->
            val first = service.drawRect(20.0, 20.0, 100.0, 100.0, "#ff0000", "#000000")
            val firstId = first.figures.single().id
            val second = service.drawCircle(70.0, 70.0, 40.0, "#00ff00")
            val secondId = second.figures.last().id

            val styled =
                service.applyEdit(
                    CanvasEdit(
                        revision = second.revision,
                        selection = setOf(0),
                        documentId = second.documentId,
                        selectionIds = setOf(firstId),
                        styleChanges =
                            listOf(
                                CanvasFigureStyleEdit(firstId, color = "#0000ff", strokeColor = "#ffffff", updateStrokeColor = true),
                            ),
                    ),
                )
            assertEquals("#0000ff", styled.figures[0].color)
            assertEquals("#ffffff", styled.figures[0].strokeColor)
            assertTrue(styled.canUndo)

            val reordered =
                service.applyEdit(
                    CanvasEdit(
                        revision = styled.revision,
                        selection = setOf(0),
                        documentId = styled.documentId,
                        selectionIds = setOf(firstId),
                        stackingAction = CanvasStackingAction.BRING_TO_FRONT,
                    ),
                )
            assertEquals(listOf(secondId, firstId), reordered.figures.map { it.id })
            assertEquals(setOf(1), reordered.selectedFigureIndices)
            assertEquals(1, service.selectAt(90.0, 90.0).selectedFigureIndices.single())

            val saved = service.saveDocument("layers")
            val reopened = service.openDocument(id = saved.id, path = null)
            assertEquals(listOf(secondId, firstId), reopened.figures.map { it.id })
            assertEquals("#0000ff", reopened.figures.last().color)
            assertEquals("#ffffff", reopened.figures.last().strokeColor)

            assertEquals(listOf(secondId, firstId), service.undo().figures.map { it.id })
            val beforeOrder = service.undo()
            assertEquals(listOf(firstId, secondId), beforeOrder.figures.map { it.id })
            assertEquals("#0000ff", beforeOrder.figures.first().color)
            val beforeStyle = service.undo()
            assertEquals("#ff0000", beforeStyle.figures.first().color)
            assertEquals(listOf(firstId, secondId), InMemoryCanvasService(service.workspaceFileService).snapshot().figures.map { it.id })
        }

    @Test
    fun `undo and redo share history across drawing and desktop edits`() =
        withCanvasService { service, workspace ->
            val drawn = service.drawRect(10.0, 20.0, 40.0, 30.0, "#fff", null)
            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = drawn.revision,
                        selection = setOf(0),
                        transforms = listOf(CanvasFigureTransform(0, 80.0, 90.0, 40.0, 30.0)),
                        documentId = drawn.documentId,
                    ),
                )

            val beforeMove = service.undo()
            assertEquals(drawn.figures, beforeMove.figures)
            assertTrue(beforeMove.canRedo)
            assertEquals(beforeMove.figures, InMemoryCanvasService(workspace).snapshot().figures)

            val beforeDraw = service.undo()
            assertTrue(beforeDraw.figures.isEmpty())
            assertFalse(beforeDraw.canUndo)
            assertEquals(beforeDraw.figures, InMemoryCanvasService(workspace).snapshot().figures)

            val afterDraw = service.redo()
            assertEquals(drawn.figures, afterDraw.figures)
            assertTrue(afterDraw.canRedo)

            val afterMove = service.redo()
            assertEquals(moved.figures, afterMove.figures)
            assertFalse(afterMove.canRedo)
            assertEquals(afterMove.figures, InMemoryCanvasService(workspace).snapshot().figures)
        }
}
