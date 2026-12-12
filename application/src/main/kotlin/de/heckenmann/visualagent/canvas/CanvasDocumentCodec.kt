package de.heckenmann.visualagent.canvas

import de.heckenmann.visualagent.model.CanvasMindMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializes toolkit-neutral editable canvas documents.
 */
internal object CanvasDocumentCodec {
    /** Current document format version. */
    const val VERSION: Int = 4

    /** Encodes the given canvas snapshot as stable UTF-8 text. */
    fun encode(snapshot: CanvasSnapshot): String =
        json.encodeToString(
            CanvasDocument(
                version = VERSION,
                zoomPercent = snapshot.zoomPercent,
                gridVisible = snapshot.gridVisible,
                figures = snapshot.figures,
                mindMaps = snapshot.mindMaps,
                documentId = snapshot.documentId,
                figureOrderIds = snapshot.figures.map(CanvasFigureSnapshot::id),
            ),
        )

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
        return document.copy(
            documentId = document.documentId.takeIf { document.version >= 3 } ?: "legacy-canvas",
            figureOrderIds = ordered.map(CanvasFigureSnapshot::id),
            figures =
                ordered.mapIndexed { index, figure ->
                    figure.copy(index = index, id = figure.id.takeIf { document.version >= 3 } ?: "legacy-canvas:$index")
                },
        )
    }

    private val json =
        Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = true
        }
}

/**
 * Persisted editable canvas document payload.
 */
@Serializable
internal data class CanvasDocument(
    val version: Int,
    val zoomPercent: Int,
    val gridVisible: Boolean,
    val figures: List<CanvasFigureSnapshot>,
    val mindMaps: List<CanvasMindMap> = emptyList(),
    val documentId: String =
        java.util.UUID
            .randomUUID()
            .toString(),
    val figureOrderIds: List<String> = emptyList(),
)
