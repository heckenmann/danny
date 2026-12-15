package de.heckenmann.visualagent.protocol

import de.heckenmann.visualagent.model.CanvasMindMap
import de.heckenmann.visualagent.model.CanvasMindMapCommand
import kotlinx.serialization.Serializable

/** Maximum number of points kept in a freehand stroke. */
const val CANVAS_STROKE_POINT_LIMIT = 2000

/** Maximum source size accepted for one SVG Canvas import. */
const val MAX_CANVAS_SVG_IMPORT_BYTES = 1_048_576

/** Toolkit-neutral canvas operations exposed across the UI/application boundary. */
interface CanvasPort {
    /** Reports the requested presentation state for the current desktop canvas. */
    fun reportView(view: CanvasViewState): Boolean

    /** Reads the current canvas snapshot. */
    fun snapshot(): CanvasSnapshot

    /** Removes all figures and returns the resulting snapshot. */
    fun clear(): CanvasSnapshot

    /** Restores the previous server-owned canvas state when one is available. */
    fun undo(): CanvasSnapshot = throw UnsupportedOperationException("Canvas undo is not available")

    /** Reapplies the next server-owned canvas state when one is available. */
    fun redo(): CanvasSnapshot = throw UnsupportedOperationException("Canvas redo is not available")

    /** Applies one semantic mind-map operation and returns the rendered canvas and logical hierarchy. */
    fun applyMindMapCommand(command: CanvasMindMapCommand): CanvasSnapshot =
        throw UnsupportedOperationException("Canvas mind maps are not available")

    /** Adds editable text and returns the resulting snapshot. */
    fun drawText(
        text: String,
        x: Double,
        y: Double,
        color: String,
    ): CanvasSnapshot

    /** Adds an editable rectangle and returns the resulting snapshot. */
    fun drawRect(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        fillColor: String,
        strokeColor: String?,
    ): CanvasSnapshot

    /** Adds an editable line and returns the resulting snapshot. */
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

    /** Adds a freehand stroke against the document revision observed when the gesture started. */
    fun drawStroke(
        points: List<CanvasPoint>,
        color: String,
        width: Double,
        expectedRevision: Long,
    ): CanvasSnapshot

    /** Adds an editable circle and returns the resulting snapshot. */
    fun drawCircle(
        centerX: Double,
        centerY: Double,
        radius: Double,
        fillColor: String,
    ): CanvasSnapshot

    /** Imports a complete SVG through the application-owned shared converter. */
    fun importSvg(svg: String): CanvasSvgImportResult = throw UnsupportedOperationException("Canvas SVG import is not available")

    /** Adds an image figure from a managed workspace-relative path. */
    fun insertImage(path: String): CanvasSnapshot

    /** Replaces the current selection with the supplied figure indices. */
    fun selectFigures(indices: Set<Int>): CanvasSnapshot

    /** Selects the top-most figure at the supplied canvas coordinate. */
    fun selectAt(
        x: Double,
        y: Double,
    ): CanvasSnapshot

    /** Moves one figure by a delta and selects it. */
    fun moveFigure(
        index: Int,
        deltaX: Double,
        deltaY: Double,
    ): CanvasSnapshot

    /** Resizes one figure and selects it. */
    fun resizeFigure(
        index: Int,
        width: Double,
        height: Double,
    ): CanvasSnapshot

    /** Deletes all currently selected figures. */
    fun deleteSelectedFigures(): CanvasSnapshot

    /** Applies a completed desktop gesture against the document revision it observed. */
    fun applyEdit(edit: CanvasEdit): CanvasSnapshot

    /** Saves the current editable document into the managed workspace. */
    fun saveDocument(requestedName: String): CanvasDocumentReference

    /** Opens an editable document by ID or relative path. */
    fun openDocument(
        id: String?,
        path: String?,
    ): CanvasSnapshot

    /** Captures the current canvas as encoded image bytes. */
    fun captureImage(format: String): CanvasImageSnapshot
}

/** Result of inserting one SVG composition, including any fidelity warnings. */
@Serializable
data class CanvasSvgImportResult(
    val snapshot: CanvasSnapshot,
    val warnings: List<String>,
)

/** Immutable canvas state transferred to the presentation client. */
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
    val documentId: String = "",
    val latestChange: CanvasChangeRecord? = null,
)

/** Payload-free summary of the latest committed change. */
@Serializable
data class CanvasChangeRecord(
    val documentId: String,
    val sequence: Long,
    val revision: Long,
    val actor: CanvasChangeActor,
    val operation: String,
    val affectedIds: List<String>,
    val addedIds: List<String> = emptyList(),
    val removedIds: List<String> = emptyList(),
)

/** Identifies whether a committed canvas change came from a user, a model, or the system. */
@Serializable
enum class CanvasChangeActor { USER, MODEL, SYSTEM }

/** Bounded page of committed changes, or an explicit request to resynchronize. */
@Serializable
data class CanvasChangePage(
    val documentId: String,
    val changes: List<CanvasChangeRecord>,
    val nextSequence: Long,
    val hasMore: Boolean,
    val resyncRequired: Boolean = false,
    val resyncReason: String? = null,
) {
    /** Builds change-page responses that ask the client to resynchronize. */
    companion object {
        /** Returns an empty page that tells the client to reload the canvas at the given sequence. */
        fun resync(
            reason: String,
            documentId: String,
            sequence: Long,
        ) = CanvasChangePage(documentId, emptyList(), sequence, false, true, reason)
    }
}

/** Immutable summary of one canvas figure. */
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
    val id: String = "",
    /** Optional presentation-only label for this layer. */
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

/** Point used by freehand canvas strokes. */
@Serializable
data class CanvasPoint(
    val x: Double,
    val y: Double,
)

/** Reference to a persisted editable canvas document. */
@Serializable
data class CanvasDocumentReference(
    val id: String,
    val relativePath: String,
    val mimeType: String,
    val sha256: String,
)

/** Encoded image produced by a canvas capture operation. */
@Serializable
data class CanvasImageSnapshot(
    val format: String,
    val mimeType: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)
