/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasBatchEdit
import de.heckenmann.danny.protocol.CanvasBatchOperation
import de.heckenmann.danny.protocol.CanvasChangeActor
import de.heckenmann.danny.protocol.CanvasEdit
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasChangeFeedTest {
    @Test
    fun `changes retain trusted attribution and undo reports removed stable IDs`() =
        withCanvasService { service, _ ->
            val userEdit = service.drawRect(10.0, 20.0, 30.0, 40.0, "#fff", null)
            val modelEdit =
                service.changeActorContext.withActor(CanvasChangeActor.MODEL, "drawText") {
                    service.drawText("model label", 50.0, 60.0, "#000")
                }
            val modelId = modelEdit.figures.last().id
            val undo = service.changeActorContext.withActor(CanvasChangeActor.MODEL, "undo") { service.undo() }

            val changes = service.changesSince(userEdit.documentId, 0, 100).changes
            assertEquals(listOf(CanvasChangeActor.USER, CanvasChangeActor.MODEL, CanvasChangeActor.MODEL), changes.map { it.actor })
            assertEquals(listOf(1L, 2L, 3L), changes.map { it.sequence })
            assertEquals(listOf(modelId), changes.last().removedIds)
            assertFalse(undo.figures.any { it.id == modelId })
        }

    @Test
    fun `one atomic batch creates one event and history survives service restart`() =
        withCanvasService { service, workspace ->
            val before = service.snapshot()
            val result =
                service.changeActorContext.withActor(CanvasChangeActor.MODEL, "batch") {
                    service.applyBatch(
                        CanvasBatchEdit(
                            before.revision,
                            before.documentId,
                            listOf(
                                CanvasBatchOperation("createRect", localId = "first", x = 1.0, y = 2.0, width = 30.0, height = 40.0),
                                CanvasBatchOperation("createText", localId = "second", x = 40.0, y = 2.0, text = "Second"),
                            ),
                        ),
                    )
                }

            val restarted = InMemoryCanvasService(workspace)
            assertEquals(result.snapshot.revision, restarted.snapshot().revision)
            val page = restarted.changesSince(before.documentId, 0, 100)
            assertEquals(1, page.changes.size)
            assertEquals(CanvasChangeActor.MODEL, page.changes.single().actor)
            assertEquals(
                2,
                page.changes
                    .single()
                    .addedIds.size,
            )
            assertEquals(result.snapshot.documentId, page.documentId)
            val resumed = restarted.drawText("after restart", 80.0, 2.0, "#000")
            assertEquals(result.snapshot.revision + 1, resumed.revision)
        }

    @Test
    fun `no-op edits add no history and expired cursors require resync`() =
        withCanvasService { service, _ ->
            val before = service.snapshot()
            service.clear()
            assertFailsWith<Exception> {
                service.applyEdit(CanvasEdit(revision = before.revision + 1, selection = emptySet()))
            }
            assertTrue(service.changesSince(before.documentId, 0, 10).changes.isEmpty())
            assertEquals(before.revision, service.snapshot().revision)
            repeat(3) { service.changesSince(before.documentId, 0, 10) }
            assertEquals(before.revision, service.snapshot().revision)

            repeat(InMemoryCanvasService.MAX_CHANGE_HISTORY + 1) { index ->
                service.drawText("$index", index.toDouble(), 0.0, "#000")
            }
            val expired = service.changesSince(service.snapshot().documentId, 0, 10)
            assertTrue(expired.resyncRequired)
            assertEquals("historyGap", expired.resyncReason)
            assertEquals(InMemoryCanvasService.MAX_CHANGE_HISTORY + 1L, expired.nextSequence)
        }

    @Test
    fun `pages continue monotonically and document replacement requests resync`() =
        withCanvasService { service, _ ->
            val initial = service.drawText("first", 0.0, 0.0, "#000")
            service.drawText("second", 10.0, 0.0, "#000")
            val first = service.changesSince(initial.documentId, 0, 1)
            val second = service.changesSince(initial.documentId, first.nextSequence, 1)

            assertTrue(first.hasMore)
            assertEquals(1L, first.nextSequence)
            assertEquals(2L, second.changes.single().sequence)
            assertFalse(second.hasMore)

            service.commitLoadedDocument(service.snapshot().copy(documentId = "replacement"))
            val replaced = service.changesSince(initial.documentId, second.nextSequence, 1)
            assertTrue(replaced.resyncRequired)
            assertEquals("documentChanged", replaced.resyncReason)
        }

    @Test
    fun `named document save and reopen restores its change cursor`() =
        withCanvasService { service, _ ->
            val created = service.drawText("saved", 0.0, 0.0, "#000")
            service.changeActorContext.withActor(CanvasChangeActor.MODEL, "drawRect") {
                service.drawRect(20.0, 0.0, 30.0, 20.0, "#fff", null)
            }
            val reference = service.saveDocument("with-history")
            service.clear()

            val reopened = service.openDocument(reference.id, null)
            val page = service.changesSince(created.documentId, 0, 10)

            assertEquals(created.documentId, reopened.documentId)
            assertEquals(listOf(1L, 2L), page.changes.map { it.sequence })
            assertEquals(CanvasChangeActor.MODEL, page.changes.last().actor)
        }

    @Test
    fun `undo across a document switch restores that document's feed`() =
        withCanvasService { service, _ ->
            val original = service.drawText("original", 0.0, 0.0, "#000")
            service.commitLoadedDocument(service.snapshot().copy(documentId = "replacement", figures = emptyList()), emptyList())

            val restored = service.undo()
            val changes = service.changesSince(original.documentId, 0, 10).changes

            assertEquals(original.figures, restored.figures)
            assertEquals(listOf(1L, 2L), changes.map { it.sequence })
            assertEquals("undo", changes.last().operation)
        }
}
