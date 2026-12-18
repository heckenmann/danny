/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasBatchEdit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun InMemoryCanvasService.applyCanvasBatch(edit: CanvasBatchEdit): CanvasBatchResult =
    synchronized(lock) {
        require(edit.revision == revision) { "Canvas changed. Call get and retry with the current revision." }
        require(edit.documentId == documentId) { "Canvas document changed. Call get and retry." }
        require(edit.operations.isNotEmpty()) { "A canvas batch must contain at least one operation." }
        require(edit.operations.size <= MAX_BATCH_OPERATIONS) { "A canvas batch may contain at most $MAX_BATCH_OPERATIONS operations." }
        require(Json.encodeToString(edit).length <= MAX_BATCH_INPUT_CHARACTERS) { "Canvas batch input exceeds the size limit." }

        val original = toSnapshot()
        var staged = original
        val localIds = linkedMapOf<String, String>()
        edit.operations.forEachIndexed { index, operation ->
            try {
                staged = staged.applyBatchOperation(operation, localIds, edit.revision, edit.documentId)
            } catch (failure: Exception) {
                throw IllegalArgumentException("Batch operation ${index + 1} failed: ${failure.message ?: "invalid operation"}")
            }
        }
        val survivingIds = staged.figures.mapTo(hashSetOf(), CanvasFigureSnapshot::id)
        val resolvedLocalIds = localIds.filterValues { it in survivingIds }
        if (staged.figures == original.figures) return@synchronized CanvasBatchResult(original, resolvedLocalIds)

        val committed = staged.copy(revision = revision + 1)
        val change = createChangeRecord(lastCommittedSnapshot, committed, "batch")
        val nextHistory = (changeHistory + listOfNotNull(change)).takeLast(CanvasDocumentCodec.MAX_CHANGE_RECORDS)
        require(CanvasDocumentCodec.encode(committed, nextHistory).length <= MAX_CANVAS_DOCUMENT_CHARACTERS) {
            "Canvas batch would exceed the editable document size limit."
        }
        persistDefaultDocument(committed, nextHistory)
        val result = commitBatchSnapshot(committed)
        CanvasBatchResult(result, resolvedLocalIds)
    }

private const val MAX_BATCH_OPERATIONS = 50
private const val MAX_BATCH_INPUT_CHARACTERS = 64 * 1024
private const val MAX_CANVAS_DOCUMENT_CHARACTERS = 16 * 1024 * 1024
