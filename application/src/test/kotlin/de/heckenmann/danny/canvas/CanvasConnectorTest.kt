/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasConnectorEdit
import de.heckenmann.danny.protocol.CanvasConnectorEditAction
import de.heckenmann.danny.protocol.CanvasConnectorEndpoint
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasPoint
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CanvasConnectorTest {
    @Test
    fun `connected arrows follow moved figures and survive document reload`() =
        withCanvasService { service, workspace ->
            val first = service.drawRect(20.0, 40.0, 80.0, 60.0, "#eeeeee", null).figures.single()
            val second = service.drawCircle(240.0, 80.0, 30.0, "#ffffff").figures.last()
            val connected =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CONNECT,
                        revision = service.snapshot().revision,
                        documentId = service.snapshot().documentId,
                        startFigureId = first.id,
                        endFigureId = second.id,
                        color = "#123456",
                        strokeStyle = "dashed",
                    ),
                )
            val connector = connected.figures.last()
            val oldStart = connector.x + connector.points.first().x to connector.y + connector.points.first().y

            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = connected.revision,
                        documentId = connected.documentId,
                        selectionIds = setOf(first.id),
                        transforms = listOf(CanvasFigureTransform(x = 60.0, y = 110.0, width = 80.0, height = 60.0, figureId = first.id)),
                    ),
                )
            val movedConnector = moved.figures.single { it.type == "arrow" }
            val newStart = movedConnector.x + movedConnector.points.first().x to movedConnector.y + movedConnector.points.first().y

            assertEquals(first.id, movedConnector.startBinding)
            assertEquals(second.id, movedConnector.endBinding)
            assertEquals("#123456", movedConnector.color)
            assertEquals("dashed", movedConnector.strokeStyle)
            assertNotEquals(oldStart, newStart)
            assertEquals(moved.figures, InMemoryCanvasService(workspace).snapshot().figures)
        }

    @Test
    fun `deleted targets detach while undo restores the connector relationship`() =
        withCanvasService { service, _ ->
            val first = service.drawRect(20.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.single()
            val second = service.drawRect(220.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.last()
            val connected =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CONNECT,
                        revision = service.snapshot().revision,
                        documentId = service.snapshot().documentId,
                        startFigureId = first.id,
                        endFigureId = second.id,
                    ),
                )
            service.selectFigures(setOf(first.index))

            val deleted = service.deleteSelectedFigures()
            val detached = deleted.figures.single { it.type == "arrow" }
            assertEquals(null, detached.startBinding)
            assertEquals(second.id, detached.endBinding)

            val undone = service.undo()
            assertEquals(first.id, undone.figures.single { it.type == "arrow" }.startBinding)
            assertEquals(connected.figures, undone.figures)
            val redone = service.redo()
            assertEquals(null, redone.figures.single { it.type == "arrow" }.startBinding)
        }

    @Test
    fun `rotated shapes use their rotated outline as the connector anchor`() =
        withCanvasService { service, _ ->
            val first = service.drawRect(20.0, 40.0, 80.0, 60.0, "#eeeeee", null).figures.single()
            val second = service.drawRect(240.0, 80.0, 40.0, 40.0, "#eeeeee", null).figures.last()
            val prepared =
                service.applyEdit(
                    CanvasEdit(
                        revision = service.snapshot().revision,
                        documentId = service.snapshot().documentId,
                        selectionIds = setOf(first.id),
                        transforms =
                            listOf(
                                CanvasFigureTransform(
                                    x = first.x,
                                    y = first.y,
                                    width = first.width,
                                    height = first.height,
                                    rotation = 90.0,
                                    figureId = first.id,
                                ),
                            ),
                    ),
                )

            val connected =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CONNECT,
                        revision = prepared.revision,
                        documentId = prepared.documentId,
                        startFigureId = first.id,
                        endFigureId = second.id,
                    ),
                )
            val connector = connected.figures.last()
            assertEquals(90.0, connector.x + connector.points.first().x)
            assertEquals(70.0, connector.y + connector.points.first().y)
        }

    @Test
    fun `connector actions reject stale revisions and can reconnect then detach endpoints`() =
        withCanvasService { service, _ ->
            val first = service.drawRect(20.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.single()
            val second = service.drawRect(220.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.last()
            val third = service.drawCircle(420.0, 60.0, 30.0, "#ffffff").figures.last()
            val initial = service.snapshot()
            assertFailsWith<CanvasOperationException> {
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CONNECT,
                        revision = initial.revision - 1,
                        documentId = initial.documentId,
                        startFigureId = first.id,
                        endFigureId = second.id,
                    ),
                )
            }
            val connected =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CONNECT,
                        revision = initial.revision,
                        documentId = initial.documentId,
                        startFigureId = first.id,
                        endFigureId = second.id,
                    ),
                )
            val connector = connected.figures.last()
            val reconnected =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.RECONNECT,
                        revision = connected.revision,
                        documentId = connected.documentId,
                        connectorId = connector.id,
                        endpoint = CanvasConnectorEndpoint.END,
                        targetFigureId = third.id,
                    ),
                )
            assertEquals(third.id, reconnected.figures.last().endBinding)
            val detached =
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.DETACH,
                        revision = reconnected.revision,
                        documentId = reconnected.documentId,
                        connectorId = connector.id,
                    ),
                )
            assertEquals(null, detached.figures.last().startBinding)
            assertEquals(null, detached.figures.last().endBinding)
            assertTrue(
                detached.figures
                    .last()
                    .points.size == 2,
            )
            assertFailsWith<CanvasOperationException> {
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.RECONNECT,
                        revision = detached.revision,
                        documentId = detached.documentId,
                        connectorId = connector.id,
                        endpoint = CanvasConnectorEndpoint.END,
                        targetFigureId = "missing-figure",
                    ),
                )
            }
        }

    @Test
    fun `free connector creation preserves bends and rejects non-finite endpoints`() =
        withCanvasService { service, _ ->
            val before = service.snapshot()
            val arrow =
                service
                    .applyConnectorEdit(
                        CanvasConnectorEdit(
                            action = CanvasConnectorEditAction.CREATE,
                            revision = before.revision,
                            documentId = before.documentId,
                            start = CanvasPoint(10.0, 10.0),
                            end = CanvasPoint(90.0, 80.0),
                            bend = CanvasPoint(4.0, -6.0),
                        ),
                    ).figures
                    .single()
            assertEquals("arrow", arrow.type)
            assertEquals(4.0, arrow.bend?.x)
            assertEquals(-6.0, arrow.bend?.y)
            assertFailsWith<IllegalArgumentException> {
                service.applyConnectorEdit(
                    CanvasConnectorEdit(
                        action = CanvasConnectorEditAction.CREATE,
                        revision = service.snapshot().revision,
                        documentId = before.documentId,
                        start = CanvasPoint(Double.NaN, 0.0),
                        end = CanvasPoint(10.0, 10.0),
                    ),
                )
            }
        }

    @Test
    fun `created arrows snap endpoints onto shapes touched by the gesture`() =
        withCanvasService { service, _ ->
            val first = service.drawRect(20.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.single()
            val second = service.drawRect(220.0, 20.0, 80.0, 60.0, "#eeeeee", null).figures.last()
            val created =
                service
                    .applyConnectorEdit(
                        CanvasConnectorEdit(
                            action = CanvasConnectorEditAction.CREATE,
                            revision = service.snapshot().revision,
                            documentId = service.snapshot().documentId,
                            start = CanvasPoint(60.0, 50.0),
                            end = CanvasPoint(260.0, 50.0),
                        ),
                    ).figures
                    .last()

            assertEquals(first.id, created.startBinding)
            assertEquals(second.id, created.endBinding)
            assertEquals(100.0, created.x + created.points.first().x)
            assertEquals(220.0, created.x + created.points.last().x)
        }
}
