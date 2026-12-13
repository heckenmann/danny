package de.heckenmann.visualagent.canvas

import de.heckenmann.visualagent.model.CanvasMindMap
import de.heckenmann.visualagent.model.CanvasMindMapCommand
import de.heckenmann.visualagent.protocol.CanvasBatchEdit
import de.heckenmann.visualagent.protocol.CanvasChangePage
import de.heckenmann.visualagent.protocol.CanvasChangeRecord
import de.heckenmann.visualagent.protocol.CanvasConnectorEdit
import de.heckenmann.visualagent.protocol.CanvasEdit
import kotlinx.serialization.Serializable

/**
 * Model-facing operations for inspecting and mutating the structured canvas.
 */
interface CanvasOperations {
    /** Accepts presentation state only for the current document. */
    fun reportView(view: de.heckenmann.visualagent.protocol.CanvasViewState): Boolean = false

    /**
     * Reads the current canvas state.
     *
     * @return Snapshot containing all known figures and view state
     */
    fun snapshot(): CanvasSnapshot

    /** Returns bounded committed changes after a document-scoped sequence cursor. */
    fun changesSince(
        documentId: String,
        afterSequence: Long,
        limit: Int,
    ): CanvasChangePage = CanvasChangePage.resync("historyUnavailable", documentId, afterSequence)

    /** Validates the current drawing without changing it. */
    fun validateLayout(request: CanvasLayoutValidationRequest): CanvasLayoutValidationReport =
        CanvasLayoutValidator.validate(snapshot(), request)

    /**
     * Removes all figures from the canvas.
     *
     * @return Snapshot after clearing
     */
    fun clear(): CanvasSnapshot

    /** Restores the previous server-owned canvas state when one is available. */
    fun undo(): CanvasSnapshot = throw UnsupportedOperationException("Canvas undo is not available")

    /** Reapplies the next server-owned canvas state when one is available. */
    fun redo(): CanvasSnapshot = throw UnsupportedOperationException("Canvas redo is not available")

    /** Applies a semantic mind-map operation and returns the resulting editable canvas. */
    fun applyMindMapCommand(command: CanvasMindMapCommand): CanvasSnapshot =
        throw UnsupportedOperationException("Canvas mind maps are not available")

    /**
     * Adds editable text to the canvas.
     *
     * @return Snapshot after insertion
     */
    fun drawText(
        text: String,
        x: Double,
        y: Double,
        color: String,
    ): CanvasSnapshot

    /**
     * Adds an editable rectangle to the canvas.
     *
     * @return Snapshot after insertion
     */
    fun drawRect(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        fillColor: String,
        strokeColor: String?,
    ): CanvasSnapshot

    /**
     * Adds an editable line to the canvas.
     *
     * @return Snapshot after insertion
     */
    fun drawLine(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        color: String,
        width: Double,
    ): CanvasSnapshot

    /** Creates, binds, reconnects, or detaches an arrow connector atomically. */
    fun applyConnectorEdit(edit: CanvasConnectorEdit): CanvasSnapshot =
        throw UnsupportedOperationException("Canvas connectors are not available")

    /**
     * Adds an editable freehand stroke to the canvas.
     *
     * @param expectedRevision Revision observed by a desktop gesture, or null for a standalone tool command
     * @return Snapshot after insertion
     */
    fun drawStroke(
        points: List<CanvasPoint>,
        color: String,
        width: Double,
        expectedRevision: Long? = null,
    ): CanvasSnapshot

    /**
     * Adds an editable circle to the canvas.
     *
     * @return Snapshot after insertion
     */
    fun drawCircle(
        centerX: Double,
        centerY: Double,
        radius: Double,
        fillColor: String,
    ): CanvasSnapshot

    /** Adds one imported vector composition and persists it as a single mutation. */
    fun importFigures(figures: List<CanvasFigureSnapshot>): CanvasSnapshot =
        throw UnsupportedOperationException("Canvas SVG import is not available")

    /**
     * Adds an editable image figure from a local file.
     *
     * @return Snapshot after insertion
     */
    fun insertImage(path: String): CanvasSnapshot

    /**
     * Replaces the current selection with a set of figure indices.
     *
     * @param indices Figure indices to select; an empty set clears the selection
     * @return Snapshot after selection
     */
    fun selectFigures(indices: Set<Int>): CanvasSnapshot

    /**
     * Selects the top-most figure at a canvas coordinate, replacing any existing selection.
     *
     * @param x Canvas X coordinate
     * @param y Canvas Y coordinate
     * @return Snapshot after hit-testing
     */
    fun selectAt(
        x: Double,
        y: Double,
    ): CanvasSnapshot

    /**
     * Moves one figure by a delta and selects it.
     *
     * @param index Figure index
     * @param deltaX Horizontal movement
     * @param deltaY Vertical movement
     * @return Snapshot after moving
     */
    fun moveFigure(
        index: Int,
        deltaX: Double,
        deltaY: Double,
    ): CanvasSnapshot

    /**
     * Resizes one figure while keeping its top-left coordinate stable and selects it.
     *
     * @param index Figure index
     * @param width New width
     * @param height New height
     * @return Snapshot after resizing
     */
    fun resizeFigure(
        index: Int,
        width: Double,
        height: Double,
    ): CanvasSnapshot

    /**
     * Deletes all currently selected figures.
     *
     * @return Snapshot after deletion
     */
    fun deleteSelectedFigures(): CanvasSnapshot

    /** Applies one completed desktop gesture to the expected document revision. */
    fun applyEdit(edit: CanvasEdit): CanvasSnapshot

    /** Applies a bounded sequence of document operations as one revision and undo step. */
    fun applyBatch(edit: CanvasBatchEdit): CanvasBatchResult = throw UnsupportedOperationException("Canvas batch edits are not available")

    /** Queues a presentation request without changing the editable document. */
    fun requestView(
        action: String,
        deltaX: Double,
        deltaY: Double,
    ): CanvasSnapshot = throw UnsupportedOperationException("No canvas view")

    /**
     * Saves the current editable canvas document into the managed workspace.
     *
     * @param requestedName Preferred document filename
     * @return Persisted canvas document reference
     */
    fun saveDocument(requestedName: String): CanvasDocumentReference

    /**
     * Opens an editable canvas document from the managed workspace.
     *
     * @param id Optional workspace file ID
     * @param path Optional workspace-relative file path
     * @return Snapshot after loading the document
     */
    fun openDocument(
        id: String?,
        path: String?,
    ): CanvasSnapshot

    /**
     * Renders the current canvas as immutable image bytes.
     *
     * @param format Image format, currently `png`
     * @return Rendered image snapshot
     */
    fun captureImage(format: String): CanvasImageSnapshot

    /** Captures one revision without changing view, selection, history, or saved workspace state. */
    fun capturePreview(
        expectedRevision: Long?,
        region: CanvasPreviewRegion?,
    ): CanvasPreviewSnapshot = throw UnsupportedOperationException("Canvas previews are not available")
}

/** Batch snapshot plus the stable IDs resolved from its declared local references. */
@Serializable
data class CanvasBatchResult(
    val snapshot: CanvasSnapshot,
    val resolvedLocalIds: Map<String, String>,
)

/** Optional crop in the full canvas capture's pixel coordinates. */
data class CanvasPreviewRegion(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

/** Bounded image bytes and the exact document revision rendered for model inspection. */
data class CanvasPreviewSnapshot(
    val image: CanvasImageSnapshot,
    val revision: Long,
    val region: CanvasPreviewRegion?,
)

/**
 * Serializable canvas state exposed to model tools.
 *
 * @property figureCount Number of figures on the active layer
 * @property zoomPercent Current zoom level as an integer percent
 * @property gridVisible Whether the editing grid is visible
 * @property selectedFigureIndices Draw-order indices of all selected figures
 * @property figures Ordered figure summaries
 */
@Serializable
data class CanvasSnapshot(
    val figureCount: Int,
    val zoomPercent: Int,
    val gridVisible: Boolean,
    val selectedFigureIndices: Set<Int> = emptySet(),
    val figures: List<CanvasFigureSnapshot>,
    val revision: Long = 0,
    val mindMaps: List<CanvasMindMap> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val viewRequests: List<de.heckenmann.visualagent.protocol.CanvasViewRequest> = emptyList(),
    val viewGeneration: Long = 0,
    val appliedView: de.heckenmann.visualagent.protocol.CanvasViewState? = null,
    val documentId: String =
        java.util.UUID
            .randomUUID()
            .toString(),
    val latestChange: CanvasChangeRecord? = null,
)

/**
 * Serializable summary of one editable canvas figure.
 *
 * @property index Figure index in draw order
 * @property type Figure type such as text, rectangle, line, circle, image, or stroke
 * @property x Figure layout X coordinate
 * @property y Figure layout Y coordinate
 * @property width Figure layout width
 * @property height Figure layout height
 */
@Serializable
data class CanvasFigureSnapshot(
    val index: Int,
    val type: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val content: String = "",
    val color: String = "",
    val strokeWidth: Double = 1.0,
    val points: List<CanvasPoint> = emptyList(),
    val strokeColor: String? = null,
    val rotation: Double = 0.0,
    val bend: CanvasPoint? = null,
    val mindMapId: String? = null,
    val mindMapNodeId: String? = null,
    val mindMapRole: String? = null,
    val id: String =
        java.util.UUID
            .randomUUID()
            .toString(),
    /** Optional presentation-only layer label. */
    val displayName: String? = null,
    /** Stable ID of the figure attached to the arrow's start endpoint. */
    val startBinding: String? = null,
    /** Stable ID of the figure attached to the arrow's end endpoint. */
    val endBinding: String? = null,
    /** Stroke pattern for line and arrow figures: solid, dashed, or dotted. */
    val strokeStyle: String = "solid",
    /** Shared editable group identity; null for an ungrouped figure. */
    val groupId: String? = null,
)

/**
 * Serializable point used by freehand stroke figures.
 *
 * @property x Canvas X coordinate
 * @property y Canvas Y coordinate
 */
@Serializable
data class CanvasPoint(
    val x: Double,
    val y: Double,
)

/**
 * Parses a `#RRGGBB`, `RRGGBB`, `#AARRGGBB`, or `AARRGGBB` string into a packed ARGB `Int`.
 *
 * Returns `null` for empty input, malformed hex, or any other length so callers can fall back
 * to a default. Used by the Compose surface and the PNG renderer to keep one parser in sync.
 *
 * @return ARGB int with full alpha when only RGB is provided, or `null` if the input is invalid
 */
fun parseHexColor(hex: String): Int? {
    if (hex.isEmpty()) return null
    val stripped = hex.removePrefix("#")
    val value = stripped.toLongOrNull(16) ?: return null
    return when (stripped.length) {
        6 -> (0xFF000000L or value).toInt()
        8 -> value.toInt()
        else -> null
    }
}

/**
 * Persisted canvas document reference in the managed workspace.
 *
 * @property id Workspace file ID
 * @property relativePath Workspace-relative path
 * @property mimeType Canvas MIME type
 * @property sha256 SHA-256 hash of the serialized document
 */
@Serializable
data class CanvasDocumentReference(
    val id: String,
    val relativePath: String,
    val mimeType: String,
    val sha256: String,
)

/**
 * Immutable rendered image snapshot of the current canvas.
 *
 * @property format Encoded image format such as `png`
 * @property mimeType MIME type for displaying the image
 * @property bytes Encoded image bytes
 * @property width Rendered image width in pixels
 * @property height Rendered image height in pixels
 */
data class CanvasImageSnapshot(
    val format: String,
    val mimeType: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)
