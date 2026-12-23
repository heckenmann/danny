/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasChangeRecord
import de.heckenmann.danny.workspace.WorkspaceFilePaths
import kotlin.io.path.readText

internal fun InMemoryCanvasService.commitLoadedDocument(
    snapshot: CanvasSnapshot,
    changes: List<CanvasChangeRecord> = emptyList(),
): CanvasSnapshot {
    val staged =
        snapshot.copy(
            revision = maxOf(snapshot.revision, changes.lastOrNull()?.revision ?: 0L),
            selectedFigureIndices = emptySet(),
        )
    val restoredChanges = changes.takeLast(InMemoryCanvasService.MAX_CHANGE_HISTORY)
    persistDefaultDocument(staged, restoredChanges)
    recordUndoPoint()
    viewGeneration++
    viewSequence = 0L
    appliedView = null
    viewRequests.clear()
    figures.clear()
    figures.addAll(staged.figures)
    mindMaps.clear()
    mindMaps.addAll(staged.mindMaps)
    changeHistory.clear()
    changeHistory.addAll(restoredChanges)
    documentId = staged.documentId
    selectedFigureIndices.clear()
    revision = staged.revision
    return toSnapshot().also { lastCommittedSnapshot = it.historyCopy() }
}

internal fun InMemoryCanvasService.saveCanvasDocument(requestedName: String): CanvasDocumentReference =
    synchronized(lock) {
        val record =
            workspaceFileService.createManagedFile(
                directoryName = InMemoryCanvasService.CANVAS_DIRECTORY,
                requestedName = requestedName.ifBlank { InMemoryCanvasService.DEFAULT_EXPLICIT_DOCUMENT_NAME }.withCanvasExtension(),
                bytes =
                    CanvasDocumentCodec
                        .encode(snapshot().copy(zoomPercent = 100, gridVisible = true), changeHistory.toList())
                        .toByteArray(Charsets.UTF_8),
                mimeType = WorkspaceFilePaths.CANVAS_MIME_TYPE,
            )
        CanvasDocumentReference(
            id = record.id,
            relativePath = record.relativePath,
            mimeType = record.mimeType,
            sha256 = checkNotNull(record.sha256),
        )
    }

internal fun InMemoryCanvasService.openCanvasDocument(
    id: String?,
    path: String?,
): CanvasSnapshot =
    synchronized(lock) {
        val record = workspaceFileService.requireFile(id, path)
        if (record.mimeType != WorkspaceFilePaths.CANVAS_MIME_TYPE) {
            throw CanvasOperationException("Invalid canvas document", "Choose a managed .canvas file.")
        }
        val (next, changes) =
            try {
                val content = workspaceFileService.resolveManagedPath(record.relativePath).readText(Charsets.UTF_8)
                val document = CanvasDocumentCodec.decode(content)
                val loaded =
                    normalizeImageReferences(document.figures).mapIndexed { index, figure ->
                        if (document.version < 3) figure.copy(id = "${record.id}:$index") else figure
                    }
                toSnapshot().copy(
                    figureCount = loaded.size,
                    figures = loaded,
                    mindMaps = document.mindMaps,
                    documentId = document.documentId.takeIf { document.version >= 3 } ?: record.id,
                    selectedFigureIndices = emptySet(),
                    revision = revision + 1,
                ) to document.changes
            } catch (failure: Exception) {
                throw CanvasOperationException(
                    "Could not open canvas document",
                    "Check that the file is a supported canvas document and that the workspace is writable.",
                    cause = failure,
                )
            }
        commitLoadedDocument(next, changes)
    }

internal fun InMemoryCanvasService.captureCanvasImage(format: String): CanvasImageSnapshot {
    val normalizedFormat = format.lowercase().ifBlank { "png" }
    require(normalizedFormat == "png") { "Only PNG canvas capture is supported during the Compose migration" }
    val snapshot = snapshot()
    val (width, height) = CanvasCaptureLimits.dimensions(snapshot)
    return CanvasImageSnapshot(
        format = "png",
        mimeType = "image/png",
        bytes = CanvasPngRenderer.render(snapshot, width, height, ::readCaptureImage),
        width = width,
        height = height,
    )
}
