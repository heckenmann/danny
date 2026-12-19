/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.model.CanvasMindMapAction
import de.heckenmann.danny.model.CanvasMindMapCommand
import de.heckenmann.danny.model.CanvasMindMapNodeInput
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTextEdit
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CanvasTextEditingTest {
    @Test
    fun `text edits preserve figure identity and style across undo redo and document reopen`() =
        withCanvasService { service, workspace ->
            val drawn = service.drawText("Draft", 12.0, 18.0, "#123456")
            val created =
                service.applyEdit(
                    CanvasEdit(
                        revision = drawn.revision,
                        documentId = drawn.documentId,
                        transforms =
                            listOf(
                                de.heckenmann.danny.protocol.CanvasFigureTransform(
                                    index = 0,
                                    x = 12.0,
                                    y = 18.0,
                                    width = drawn.figures.single().width,
                                    height = drawn.figures.single().height,
                                    rotation = 18.0,
                                    figureId = drawn.figures.single().id,
                                ),
                            ),
                    ),
                )
            val original = created.figures.single()
            val beforeEdit = service.snapshot()
            val changed = editText(service, beforeEdit, original.id, "A revised\nlabel")

            val edited = changed.figures.single()
            assertEquals(original.id, edited.id)
            assertEquals("A revised\nlabel", edited.content)
            assertEquals(original.x, edited.x)
            assertEquals(original.y, edited.y)
            assertEquals(original.color, edited.color)
            assertEquals(original.rotation, edited.rotation)
            assertEquals(
                "Draft",
                service
                    .undo()
                    .figures
                    .single()
                    .content,
            )
            assertEquals(
                "A revised\nlabel",
                service
                    .redo()
                    .figures
                    .single()
                    .content,
            )
            assertEquals(
                "A revised\nlabel",
                InMemoryCanvasService(workspace)
                    .snapshot()
                    .figures
                    .single()
                    .content,
            )
        }

    @Test
    fun `stale text edits are rejected and mind map labels update their semantic node`() =
        withCanvasService { service, _ ->
            val created = service.drawText("Text", 0.0, 0.0, "#fff")
            val figureId = created.figures.single().id
            service.drawCircle(30.0, 30.0, 10.0, "#000")
            assertFailsWith<CanvasOperationException> { editText(service, created, figureId, "Stale") }

            val map = service.applyMindMapCommand(CanvasMindMapCommand(CanvasMindMapAction.CREATE, root = CanvasMindMapNodeInput("Root")))
            val node =
                map.mindMaps
                    .single()
                    .nodes
                    .single()
            val label = map.figures.single { it.mindMapNodeId == node.id && it.mindMapRole == "node-label" }
            val updated = editText(service, map, label.id, "Renamed root")
            assertEquals(
                "Renamed root",
                updated.mindMaps
                    .single()
                    .nodes
                    .single()
                    .text,
            )
            assertEquals("Renamed root", updated.figures.single { it.id == label.id }.content)
        }

    private fun editText(
        service: InMemoryCanvasService,
        snapshot: CanvasSnapshot,
        figureId: String,
        text: String,
    ) = service.applyEdit(
        CanvasEdit(
            revision = snapshot.revision,
            documentId = snapshot.documentId,
            selectionIds = setOf(figureId),
            textChanges = listOf(CanvasFigureTextEdit(figureId, text)),
        ),
    )
}
