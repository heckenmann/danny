/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import de.heckenmann.danny.workspace.WorkspaceFileService
import org.junit.jupiter.api.Test
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CanvasDocumentRevisionTest {
    @Test
    fun `failed open preserves memory and the auto-saved document`() =
        withCanvasService { service, workspace ->
            val before = service.drawText("Current document", 0.0, 0.0, "#fff")
            val invalid =
                workspace.createManagedFile(
                    directoryName = "canvas",
                    requestedName = "corrupt.canvas",
                    bytes = "invalid canvas".toByteArray(),
                    mimeType = WorkspaceFilePaths.CANVAS_MIME_TYPE,
                )
            val rejected = assertFailsWith<CanvasOperationException> { service.openDocument(invalid.id, null) }

            assertEquals("Could not open canvas document", rejected.summary)
            assertEquals(before, service.snapshot())
            assertEquals(before.figures, InMemoryCanvasService(workspace).snapshot().figures)
        }

    @Test
    fun `opening another document invalidates old transforms and freehand strokes`() =
        withCanvasService { service, workspace ->
            service.drawCircle(30.0, 30.0, 10.0, "#0f0")
            val saved = service.saveDocument("circle")
            val before = service.drawText("Current document", 0.0, 0.0, "#fff")
            val opened = service.openDocument(saved.id, null)
            val stroke = listOf(CanvasPoint(0.0, 0.0), CanvasPoint(8.0, 12.0))

            assertFailsWith<CanvasOperationException> {
                service.applyEdit(CanvasEdit(before.revision, setOf(0), deleteSelection = true, documentId = before.documentId))
            }
            val staleStroke =
                assertFailsWith<CanvasOperationException> {
                    service.drawStroke(stroke, "#ffffff", 2.0, expectedRevision = before.revision)
                }
            assertEquals("Canvas changed", staleStroke.summary)
            assertEquals(opened, service.snapshot())
            assertEquals(opened.figures, InMemoryCanvasService(workspace).snapshot().figures)
            assertEquals(2, service.drawStroke(stroke, "#ffffff", 2.0, expectedRevision = opened.revision).figureCount)
        }

    @Test
    fun `stable figure IDs target the same element after reindexing and reject another document`() =
        withCanvasService { service, _ ->
            service.drawCircle(20.0, 20.0, 10.0, "#0f0")
            val rectangle = service.drawRect(100.0, 100.0, 40.0, 30.0, "#f00", null).figures.last()
            val beforeDelete = service.snapshot()
            service.selectFigures(setOf(0))
            service.deleteSelectedFigures()
            val current = service.snapshot()

            val moved =
                service.applyEdit(
                    CanvasEdit(
                        revision = current.revision,
                        documentId = current.documentId,
                        selectionIds = setOf(rectangle.id),
                        transforms =
                            listOf(
                                CanvasFigureTransform(x = 160.0, y = 180.0, width = 40.0, height = 30.0, figureId = rectangle.id),
                            ),
                    ),
                )

            assertEquals(rectangle.id, moved.figures.single().id)
            assertEquals(160.0, moved.figures.single().x)
            assertFailsWith<CanvasOperationException> {
                service.applyEdit(
                    CanvasEdit(
                        revision = moved.revision,
                        documentId = moved.documentId,
                        selectionIds = setOf(rectangle.id),
                        transforms =
                            listOf(
                                CanvasFigureTransform(index = 1, x = 0.0, y = 0.0, width = 40.0, height = 30.0, figureId = rectangle.id),
                            ),
                    ),
                )
            }
            assertEquals(moved, service.snapshot())
            assertFailsWith<CanvasOperationException> {
                service.applyEdit(CanvasEdit(moved.revision, documentId = "another-document", selectionIds = setOf(rectangle.id)))
            }
        }
}

internal fun withCanvasService(block: (InMemoryCanvasService, WorkspaceFileService) -> Unit) {
    val directory = createTempDirectory("danny-canvas-test")
    try {
        val dbPath = directory.resolve("data/danny.db").toString()
        val workspace = WorkspaceFileService(FakeCanvasWorkspaceFileStore(), dbPath)
        block(InMemoryCanvasService(workspace), workspace)
    } finally {
        directory.toFile().deleteRecursively()
    }
}

private class FakeCanvasWorkspaceFileStore : WorkspaceFileStore {
    private val records = linkedMapOf<String, WorkspaceFileRecord>()

    override fun saveWorkspaceFile(record: WorkspaceFileRecord) {
        records[record.id] = record
    }

    override fun listWorkspaceFiles(): List<WorkspaceFileRecord> = records.values.toList()

    override fun getWorkspaceFile(id: String): WorkspaceFileRecord? = records[id]

    override fun getWorkspaceFileByPath(relativePath: String): WorkspaceFileRecord? =
        records.values.firstOrNull { it.relativePath == relativePath }

    override fun deleteWorkspaceFile(id: String): Boolean = records.remove(id) != null

    override fun reconcileWorkspaceFile(
        expected: WorkspaceFileRecord?,
        observed: WorkspaceFileRecord,
    ): Boolean {
        if (expected != null && getWorkspaceFile(expected.id) != expected) return false
        if (getWorkspaceFileByPath(observed.relativePath)?.id?.let { it != expected?.id } == true) return false
        saveWorkspaceFile(observed)
        return true
    }

    override fun deleteWorkspaceFileIfCurrent(expected: WorkspaceFileRecord): Boolean =
        getWorkspaceFile(expected.id) == expected && deleteWorkspaceFile(expected.id)
}
