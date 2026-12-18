/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.model.CanvasMindMapAction
import de.heckenmann.danny.model.CanvasMindMapCommand
import de.heckenmann.danny.model.CanvasMindMapNodeInput
import de.heckenmann.danny.protocol.CanvasBatchEdit
import de.heckenmann.danny.protocol.CanvasBatchOperation
import org.junit.jupiter.api.Test
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasBatchEditsTest {
    @Test
    fun `mixed edits persist as one revision and one undo step`() =
        withCanvasService { service, workspace ->
            val before = service.snapshot()
            val result =
                service.applyBatch(
                    CanvasBatchEdit(
                        before.revision,
                        before.documentId,
                        listOf(
                            CanvasBatchOperation("createRect", localId = "card", x = 10.0, y = 20.0, width = 100.0, height = 60.0),
                            CanvasBatchOperation("move", localRef = "card", deltaX = 15.0, deltaY = 5.0),
                            CanvasBatchOperation("resize", localRef = "card", width = 140.0, height = 80.0),
                            CanvasBatchOperation("setStyle", localRef = "card", color = "#123456"),
                            CanvasBatchOperation("createLine", localId = "connector", x1 = 160.0, y1 = 90.0, x2 = 140.0, y2 = 110.0),
                        ),
                    ),
                )

            val figure = result.snapshot.figures.first()
            val line = result.snapshot.figures.last()
            assertEquals(before.revision + 1, result.snapshot.revision)
            assertEquals(25.0, figure.x)
            assertEquals(25.0, figure.y)
            assertEquals(140.0, figure.width)
            assertEquals(80.0, figure.height)
            assertEquals("#123456", figure.color)
            assertEquals(figure.id, result.resolvedLocalIds["card"])
            assertEquals("line", line.type)
            assertEquals(140.0, line.x)
            assertEquals(90.0, line.y)
            assertEquals(listOf(CanvasPoint(20.0, 0.0), CanvasPoint(0.0, 20.0)), line.points)
            assertEquals(line.id, result.resolvedLocalIds["connector"])
            assertEquals(result.snapshot.figures, InMemoryCanvasService(workspace).snapshot().figures)

            val undone = service.undo()
            assertTrue(undone.figures.isEmpty())
            assertEquals(before.revision + 2, undone.revision)
            assertEquals(result.snapshot.figures, service.redo().figures)
        }

    @Test
    fun `invalid middle operation leaves document history and persistence untouched`() =
        withCanvasService { service, workspace ->
            val before = service.drawRect(1.0, 2.0, 30.0, 40.0, "#fff", null)
            val edit =
                CanvasBatchEdit(
                    before.revision,
                    before.documentId,
                    listOf(
                        CanvasBatchOperation("createText", localId = "new", x = 1.0, y = 2.0, text = "staged"),
                        CanvasBatchOperation("move", localRef = "new", deltaX = 1.0, deltaY = 1.0),
                        CanvasBatchOperation("delete", localRef = "missing"),
                    ),
                )

            val error = assertFailsWith<IllegalArgumentException> { service.applyBatch(edit) }

            assertTrue(error.message.orEmpty().contains("operation 3 failed"))
            assertEquals(before, service.snapshot())
            assertEquals(before.figures, InMemoryCanvasService(workspace).snapshot().figures)
            assertTrue(service.undo().figures.isEmpty())
            assertEquals(before.figures, service.redo().figures)
        }

    @Test
    fun `stale revision and invalid persistence do not partially commit`() =
        withCanvasService { service, _ ->
            val stale = service.snapshot()
            val current = service.drawRect(1.0, 2.0, 30.0, 40.0, "#fff", null)
            val staleEdit =
                CanvasBatchEdit(
                    stale.revision,
                    stale.documentId,
                    listOf(CanvasBatchOperation("delete", figureId = current.figures.single().id)),
                )
            assertFailsWith<IllegalArgumentException> { service.applyBatch(staleEdit) }
            assertEquals(current, service.snapshot())

            val blockedPath = service.defaultDocumentPath()
            blockedPath.deleteExisting()
            blockedPath.createDirectories()
            blockedPath.resolve("blocker").writeText("keep the target directory non-empty")
            val edit =
                CanvasBatchEdit(
                    current.revision,
                    current.documentId,
                    listOf(CanvasBatchOperation("createText", localId = "new", x = 1.0, y = 2.0, text = "staged")),
                )
            assertFailsWith<Exception> { service.applyBatch(edit) }
            assertEquals(current, service.snapshot())
        }

    @Test
    fun `empty batches and duplicate local IDs are rejected without mutations`() =
        withCanvasService { service, _ ->
            val before = service.snapshot()
            assertFailsWith<IllegalArgumentException> {
                service.applyBatch(
                    CanvasBatchEdit(before.revision, before.documentId, emptyList()),
                )
            }
            val repeatedId =
                CanvasBatchEdit(
                    before.revision,
                    before.documentId,
                    listOf(
                        CanvasBatchOperation("createRect", localId = "same", x = 0.0, y = 0.0, width = 10.0, height = 10.0),
                        CanvasBatchOperation("createRect", localId = "same", x = 20.0, y = 0.0, width = 10.0, height = 10.0),
                    ),
                )
            assertFailsWith<IllegalArgumentException> { service.applyBatch(repeatedId) }
            assertEquals(before, service.snapshot())
        }

    @Test
    fun `operation count and payload limits reject the whole batch`() =
        withCanvasService { service, _ ->
            val before = service.snapshot()
            val tooManyOperations =
                CanvasBatchEdit(
                    before.revision,
                    before.documentId,
                    List(51) { index -> CanvasBatchOperation("createText", localId = "text$index", x = 0.0, y = 0.0, text = "x") },
                )
            val tooMuchText =
                CanvasBatchEdit(
                    before.revision,
                    before.documentId,
                    listOf(CanvasBatchOperation("createText", localId = "large", x = 0.0, y = 0.0, text = "x".repeat(65_000))),
                )

            val operationLimitError = assertFailsWith<IllegalArgumentException> { service.applyBatch(tooManyOperations) }
            val payloadLimitError = assertFailsWith<IllegalArgumentException> { service.applyBatch(tooMuchText) }
            assertTrue(operationLimitError.message.orEmpty().contains("at most 50"))
            assertTrue(payloadLimitError.message.orEmpty().contains("size limit"))
            assertEquals(before, service.snapshot())
        }

    @Test
    fun `batch geometry changes reject semantic mind-map figures without altering map state`() =
        withCanvasService { service, _ ->
            val map =
                service.applyMindMapCommand(
                    CanvasMindMapCommand(
                        action = CanvasMindMapAction.CREATE,
                        root = CanvasMindMapNodeInput("root"),
                    ),
                )
            val card = map.figures.first { it.mindMapRole == "node-card" }
            val edit =
                CanvasBatchEdit(
                    map.revision,
                    map.documentId,
                    listOf(CanvasBatchOperation("move", figureId = card.id, deltaX = 12.0, deltaY = 4.0)),
                )

            assertFailsWith<IllegalArgumentException> { service.applyBatch(edit) }
            assertEquals(map, service.snapshot())
        }

    @Test
    fun `final editable document size is bounded before persistence`() =
        withCanvasService { service, _ ->
            val repeatedContent = "\n".repeat(8_000)
            service.figures.addAll(
                List(1_100) { index ->
                    CanvasFigureSnapshot(index, "text", 0.0, 0.0, 80.0, 24.0, content = repeatedContent)
                },
            )
            service.revision = 1
            val before = service.snapshot()
            val edit =
                CanvasBatchEdit(
                    before.revision,
                    before.documentId,
                    listOf(CanvasBatchOperation("createRect", localId = "new", x = 0.0, y = 0.0, width = 8.0, height = 8.0)),
                )

            val failure = assertFailsWith<IllegalArgumentException> { service.applyBatch(edit) }

            assertTrue(failure.message.orEmpty().contains("document size limit"))
            assertEquals(before.figures, service.snapshot().figures)
            assertEquals(before.revision, service.snapshot().revision)
        }
}
