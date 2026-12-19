/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.model.CanvasMindMap
import de.heckenmann.danny.protocol.CanvasChangeRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializes toolkit-neutral editable canvas documents.
 */
internal object CanvasDocumentCodec {
    /** Current document format version. */
    const val VERSION: Int = 7
    const val MAX_CHANGE_RECORDS: Int = 500

    /** Encodes the given canvas snapshot as stable UTF-8 text. */
    fun encode(
        snapshot: CanvasSnapshot,
        changes: List<CanvasChangeRecord> = emptyList(),
    ): String {
        require(changes.size <= MAX_CHANGE_RECORDS) { "Canvas document contains too many change records." }
        return json.encodeToString(
            CanvasDocument(
                version = VERSION,
                zoomPercent = snapshot.zoomPercent,
                gridVisible = snapshot.gridVisible,
                figures = snapshot.figures,
                mindMaps = snapshot.mindMaps,
                documentId = snapshot.documentId,
                figureOrderIds = snapshot.figures.map(CanvasFigureSnapshot::id),
                changes = changes,
            ),
        )
    }

    /** Decodes editable canvas state from UTF-8 text. */
    fun decode(text: String): CanvasDocument {
        val document = json.decodeFromString<CanvasDocument>(text)
        require(document.version in 1..VERSION) { "Unsupported canvas document version: ${document.version}" }
        document.mindMaps.forEach(CanvasMindMap::validate)
        val ordinary = document.figures.filter { it.mindMapId == null }
        val projected = ordinary + document.mindMaps.flatMap(CanvasMindMap::toFigures)
        val persistedIds = projected.map(CanvasFigureSnapshot::id)
        require(persistedIds.none(String::isBlank) && persistedIds.distinct().size == persistedIds.size) {
            "Canvas figure IDs must be non-empty and unique within a document."
        }
        val ordered =
            if (document.version >= 4 && document.figureOrderIds.isNotEmpty()) {
                val order = document.figureOrderIds.withIndex().associate { it.value to it.index }
                projected.sortedWith(compareBy<CanvasFigureSnapshot> { order[it.id] ?: Int.MAX_VALUE })
            } else {
                projected
            }
        val resolvedDocumentId = document.documentId.takeIf { document.version >= 3 } ?: "legacy-canvas"
        val bindableIds =
            ordered
                .filter { it.type in setOf("rectangle", "circle", "triangle") && it.mindMapRole != "connector" }
                .mapTo(hashSetOf(), CanvasFigureSnapshot::id)
        require(document.changes.size <= MAX_CHANGE_RECORDS) { "Canvas document contains too many change records." }
        require(
            document.changes.all { change ->
                change.documentId == resolvedDocumentId &&
                    change.sequence > 0 &&
                    change.revision > 0 &&
                    change.operation.length in 1..64 &&
                    change.affectedIds.size <= MAX_PERSISTED_CHANGE_IDS &&
                    change.affectedIds.none(String::isBlank) &&
                    change.affectedIds.distinct().size == change.affectedIds.size &&
                    change.addedIds.all(change.affectedIds::contains) &&
                    change.removedIds.all(change.affectedIds::contains)
            },
        ) {
            "Canvas document change records are invalid."
        }
        require(document.changes.zipWithNext().all { (first, second) -> second.sequence > first.sequence }) {
            "Canvas document change sequences must increase."
        }
        return document.copy(
            documentId = resolvedDocumentId,
            figureOrderIds = ordered.map(CanvasFigureSnapshot::id),
            figures =
                ordered.mapIndexed { index, figure ->
                    val id = figure.id.takeIf { document.version >= 3 } ?: "legacy-canvas:$index"
                    figure.copy(
                        index = index,
                        id = id,
                        startBinding = figure.startBinding?.takeIf { it in bindableIds },
                        endBinding = figure.endBinding?.takeIf { it in bindableIds },
                    )
                },
        )
    }

    private val json =
        Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    private const val MAX_PERSISTED_CHANGE_IDS = 2_000
}

/**
 * Persisted editable canvas document payload.
 */
@Serializable
internal data class CanvasDocument(
    /** Format version used to validate and interpret the serialized payload. */
    val version: Int,
    /** Canvas zoom expressed as a percentage of the original scale. */
    val zoomPercent: Int,
    /** Whether the alignment grid is visible in the restored document. */
    val gridVisible: Boolean,
    /** Stored figure snapshots; mind-map projections are rebuilt when decoding. */
    val figures: List<CanvasFigureSnapshot>,
    /** Semantic mind maps used to reconstruct their projected figures. */
    val mindMaps: List<CanvasMindMap> = emptyList(),
    /** Stable document identity used to associate persisted change records. */
    val documentId: String =
        java.util.UUID
            .randomUUID()
            .toString(),
    /** Figure IDs in drawing order, used to restore layering during decoding. */
    val figureOrderIds: List<String> = emptyList(),
    /** Persisted change records in increasing sequence order. */
    val changes: List<CanvasChangeRecord> = emptyList(),
)
