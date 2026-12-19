/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasSelectionAction
import de.heckenmann.danny.protocol.CanvasSelectionOperation
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class CanvasSelectionOperationsTest {
    @Test
    fun `aligns rotated and mixed size figures using visible bounds`() =
        withCanvasService { service, _ ->
            service.drawRect(20.0, 20.0, 40.0, 20.0, "#fff", null)
            service.drawRect(140.0, 40.0, 70.0, 30.0, "#fff", null)
            val before = service.snapshot()
            service.applyEdit(
                CanvasEdit(
                    revision = before.revision,
                    documentId = before.documentId,
                    selectionIds = before.figures.mapTo(linkedSetOf()) { it.id },
                    transforms =
                        listOf(
                            CanvasFigureTransform(
                                figureId = before.figures[1].id,
                                x = before.figures[1].x,
                                y = before.figures[1].y,
                                width = before.figures[1].width,
                                height = before.figures[1].height,
                                rotation = 35.0,
                            ),
                        ),
                ),
            )
            val rotated = service.snapshot()
            val aligned = operation(service, rotated, CanvasSelectionAction.ALIGN_LEFT)

            assertEquals(aligned.figures[0].layoutBounds().left, aligned.figures[1].layoutBounds().left, 1e-8)
            assertEquals(35.0, aligned.figures[1].rotation)
        }

    @Test
    fun `distributes five mixed size figures with explicit spacing`() =
        withCanvasService { service, _ ->
            listOf(20.0, 32.0, 18.0, 44.0, 27.0).forEachIndexed { index, width ->
                service.drawRect(index * 70.0, 10.0, width, 15.0 + index, "#fff", null)
            }
            service.selectFigures(
                service
                    .snapshot()
                    .figures.indices
                    .toSet(),
            )
            val before = service.snapshot()
            val distributed = operation(service, before, CanvasSelectionAction.DISTRIBUTE_HORIZONTAL, spacing = 12.0)
            val ordered = distributed.figures.sortedBy { it.layoutBounds().left }
            ordered.zipWithNext().forEach { (first, second) ->
                assertEquals(12.0, second.layoutBounds().left - first.layoutBounds().right, 1e-8)
            }
        }

    @Test
    fun `equal distribution is deterministic with ties and rejects insufficient space`() =
        withCanvasService { service, _ ->
            service.drawRect(0.0, 0.0, 40.0, 10.0, "#fff", null)
            service.drawRect(0.0, 20.0, 40.0, 10.0, "#fff", null)
            service.drawRect(100.0, 40.0, 40.0, 10.0, "#fff", null)
            service.selectFigures(
                service
                    .snapshot()
                    .figures.indices
                    .toSet(),
            )
            val initial = service.snapshot()
            val spaced = operation(service, initial, CanvasSelectionAction.DISTRIBUTE_HORIZONTAL)
            assertEquals(0.0, spaced.figures[0].layoutBounds().left)
            assertEquals(50.0, spaced.figures[1].layoutBounds().left)
            assertEquals(100.0, spaced.figures[2].layoutBounds().left)

            val cramped =
                spaced.copy(
                    figures =
                        spaced.figures.mapIndexed { index, figure ->
                            if (index == 2) figure.copy(x = 75.0) else figure.copy(x = index * 10.0)
                        },
                )
            service.figures.clear()
            service.figures.addAll(cramped.figures)
            val before = service.snapshot()
            assertFailsWith<CanvasOperationException> {
                operation(service, before, CanvasSelectionAction.DISTRIBUTE_HORIZONTAL)
            }
        }

    @Test
    fun `single selection rejects alignment while explicit distribution handles two figures`() =
        withCanvasService { service, _ ->
            service.drawRect(0.0, 0.0, 30.0, 20.0, "#fff", null)
            val one = service.snapshot()
            assertFailsWith<CanvasOperationException> { operation(service, one, CanvasSelectionAction.ALIGN_LEFT) }
            service.drawRect(90.0, 0.0, 20.0, 20.0, "#fff", null)
            service.selectFigures(
                service
                    .snapshot()
                    .figures.indices
                    .toSet(),
            )
            val two = service.snapshot()
            val spaced = operation(service, two, CanvasSelectionAction.DISTRIBUTE_HORIZONTAL, spacing = 18.0)
            assertEquals(18.0, spaced.figures[1].layoutBounds().left - spaced.figures[0].layoutBounds().right, 1e-8)
        }

    @Test
    fun `matches both dimensions against the selected reference without moving figures`() =
        withCanvasService { service, _ ->
            service.drawRect(20.0, 30.0, 100.0, 60.0, "#fff", null)
            service.drawRect(180.0, 90.0, 24.0, 12.0, "#fff", null)
            service.selectFigures(setOf(0, 1))
            val selected = service.snapshot()
            val referenceId = selected.figures[0].id
            val first =
                service.applyEdit(
                    CanvasEdit(
                        revision = selected.revision,
                        documentId = selected.documentId,
                        selectionIds = selected.figures.mapTo(linkedSetOf()) { it.id },
                        selectionOperation = CanvasSelectionOperation(CanvasSelectionAction.MATCH_WIDTH, referenceFigureId = referenceId),
                    ),
                )
            val target = first.figures[1]
            assertEquals(100.0, target.width)
            assertEquals(12.0, target.height)
            assertEquals(180.0, target.x)
            val matchedHeight =
                service.applyEdit(
                    CanvasEdit(
                        revision = first.revision,
                        documentId = first.documentId,
                        selectionIds = first.figures.mapTo(linkedSetOf()) { it.id },
                        selectionOperation = CanvasSelectionOperation(CanvasSelectionAction.MATCH_HEIGHT, referenceFigureId = referenceId),
                    ),
                )
            assertEquals(60.0, matchedHeight.figures[1].height)
            assertEquals(100.0, matchedHeight.figures[1].width)
            assertEquals(180.0, matchedHeight.figures[1].x)
        }

    @Test
    fun `selection operations reject stale revisions without changing the document`() =
        withCanvasService { service, _ ->
            service.drawRect(0.0, 0.0, 30.0, 20.0, "#fff", null)
            service.drawRect(80.0, 10.0, 20.0, 30.0, "#fff", null)
            val current = service.snapshot()
            val stale = current.copy(revision = current.revision - 1)

            assertFailsWith<CanvasOperationException> {
                operation(service, stale, CanvasSelectionAction.ALIGN_LEFT)
            }
            assertEquals(current.figures, service.snapshot().figures)
            assertEquals(current.revision, service.snapshot().revision)
        }

    @Test
    fun `group moves as one unit and ungroup preserves world geometry through persistence`() =
        withCanvasService { service, workspace ->
            service.drawRect(10.0, 20.0, 30.0, 15.0, "#fff", null)
            service.drawRect(90.0, 45.0, 20.0, 24.0, "#fff", null)
            service.selectFigures(
                service
                    .snapshot()
                    .figures.indices
                    .toSet(),
            )
            val grouped = operation(service, service.snapshot(), CanvasSelectionAction.GROUP)
            assertContentEquals(PNG_SIGNATURE, CanvasPngRenderer.render(grouped, 180, 100).copyOfRange(0, PNG_SIGNATURE.size))
            assertEquals(
                1,
                grouped.figures
                    .map { it.groupId }
                    .distinct()
                    .size,
            )
            val positions = grouped.figures.map { it.id to (it.x to it.y) }.toMap()
            service.selectFigures(setOf(0))
            val selected = service.snapshot()
            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = selected.revision,
                        documentId = selected.documentId,
                        selectionIds = setOf(selected.figures.first().id),
                        transforms =
                            listOf(
                                CanvasFigureTransform(
                                    figureId = selected.figures.first().id,
                                    x = selected.figures.first().x + 25,
                                    y = selected.figures.first().y + 10,
                                    width = selected.figures.first().width,
                                    height = selected.figures.first().height,
                                ),
                            ),
                    ),
                )
            assertEquals(positions.getValue(moved.figures[0].id).first + 25, moved.figures[0].x)
            assertEquals(positions.getValue(moved.figures[1].id).first + 25, moved.figures[1].x)

            val reopened = InMemoryCanvasService(workspace).snapshot()
            assertEquals(moved.figures.map { it.groupId }, reopened.figures.map { it.groupId })
            val ungrouped = operation(service, moved, CanvasSelectionAction.UNGROUP)
            assertEquals(listOf(null, null), ungrouped.figures.map { it.groupId })
            assertEquals(moved.figures.map { it.x to it.y }, ungrouped.figures.map { it.x to it.y })
            assertEquals(moved.figures, service.undo().figures)
        }

    @Test
    fun `duplicate creates fresh IDs and remaps internal connector references`() =
        withCanvasService { service, _ ->
            service.drawRect(10.0, 20.0, 30.0, 15.0, "#fff", null)
            service.drawRect(90.0, 45.0, 20.0, 24.0, "#fff", null)
            val before = service.snapshot()
            val firstId = before.figures[0].id
            val secondId = before.figures[1].id
            service.figures[0] = service.figures[0].copy(groupId = "shared-group")
            service.figures[1] = service.figures[1].copy(groupId = "shared-group")
            service.figures +=
                CanvasFigureSnapshot(
                    index = service.figures.size,
                    type = "arrow",
                    x = 20.0,
                    y = 30.0,
                    width = 60.0,
                    height = 25.0,
                    points = listOf(CanvasPoint(0.0, 0.0), CanvasPoint(60.0, 25.0)),
                    startBinding = firstId,
                    endBinding = secondId,
                )
            service.figures[2] = service.figures[2].copy(groupId = "shared-group")
            service.persistMutation()
            service.selectFigures(setOf(0))
            val selected = service.snapshot()
            val duplicated = operation(service, selected, CanvasSelectionAction.DUPLICATE)
            val copies = duplicated.figures.takeLast(3)
            assertEquals(3, copies.map { it.id }.distinct().size)
            assertEquals(
                1,
                copies
                    .map { it.groupId }
                    .filterNotNull()
                    .distinct()
                    .size,
            )
            assertNotEquals("shared-group", copies.first().groupId)
            assertEquals(copies[0].id, copies[2].startBinding)
            assertEquals(copies[1].id, copies[2].endBinding)
            val undone = service.undo()
            assertEquals(3, undone.figures.size)
            val redone = service.redo()
            assertEquals(copies.map { it.id }, redone.figures.takeLast(3).map { it.id })
        }

    private fun operation(
        service: InMemoryCanvasService,
        snapshot: CanvasSnapshot,
        action: CanvasSelectionAction,
        spacing: Double? = null,
    ): CanvasSnapshot =
        service.applyEdit(
            CanvasEdit(
                revision = snapshot.revision,
                documentId = snapshot.documentId,
                selectionIds =
                    snapshot.selectedFigureIndices
                        .mapNotNullTo(linkedSetOf()) { snapshot.figures.getOrNull(it)?.id }
                        .ifEmpty { snapshot.figures.mapTo(linkedSetOf()) { it.id } },
                selectionOperation = CanvasSelectionOperation(action = action, spacing = spacing),
            ),
        )

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
