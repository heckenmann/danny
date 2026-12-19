/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.model.CanvasMindMap
import de.heckenmann.danny.model.CanvasMindMapCommand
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
    /** Canvas state after the imported composition has been inserted. */
    val snapshot: CanvasSnapshot,
    /** Fidelity limitations encountered while converting the source SVG. */
    val warnings: List<String>,
)

/** Immutable canvas state transferred to the presentation client. */
@Serializable
data class CanvasSnapshot(
    /** Number of editable figures in the document. */
    val figureCount: Int,
    /** Current zoom expressed as a percentage of the original scale. */
    val zoomPercent: Int,
    /** Whether the alignment grid is shown. */
    val gridVisible: Boolean,
    /** Selected figures identified by their positions in this snapshot. */
    val selectedFigureIndices: Set<Int> = emptySet(),
    /** Figure summaries in drawing order. */
    val figures: List<CanvasFigureSnapshot>,
    /** Server revision that revision-bound edits must reference. */
    val revision: Long = 0,
    /** Semantic hierarchies for the mind maps drawn in this document. */
    val mindMaps: List<CanvasMindMap> = emptyList(),
    /** Whether the server can restore a previous state. */
    val canUndo: Boolean = false,
    /** Whether the server can reapply an undone state. */
    val canRedo: Boolean = false,
    /** Pending presentation requests for the client to apply in sequence. */
    val viewRequests: List<de.heckenmann.danny.protocol.CanvasViewRequest> = emptyList(),
    /** Generation that scopes view reports to the current document presentation. */
    val viewGeneration: Long = 0,
    /** Latest desktop view state accepted by the server. */
    val appliedView: de.heckenmann.danny.protocol.CanvasViewState? = null,
    /** Stable identity of the document represented by the snapshot. */
    val documentId: String = "",
    /** Most recent committed edit summary, if one is available. */
    val latestChange: CanvasChangeRecord? = null,
)

/** Payload-free summary of the latest committed change. */
@Serializable
data class CanvasChangeRecord(
    /** Document to which the committed change applies. */
    val documentId: String,
    /** Sequence number used to resume reading the document's changes. */
    val sequence: Long,
    /** Document revision produced by the operation. */
    val revision: Long,
    /** Whether the user, model, or system initiated the change. */
    val actor: CanvasChangeActor,
    /** Name of the committed operation. */
    val operation: String,
    /** Identifiers of figures touched by the operation. */
    val affectedIds: List<String>,
    /** Identifiers first introduced by the operation. */
    val addedIds: List<String> = emptyList(),
    /** Identifiers removed from the document by the operation. */
    val removedIds: List<String> = emptyList(),
)

/** Identifies whether a committed canvas change came from a user, a model, or the system. */
@Serializable
enum class CanvasChangeActor { USER, MODEL, SYSTEM }

/** Bounded page of committed changes, or an explicit request to resynchronize. */
@Serializable
data class CanvasChangePage(
    /** Document whose change stream is being read. */
    val documentId: String,
    /** Changes returned in sequence order for this page. */
    val changes: List<CanvasChangeRecord>,
    /** Cursor to pass when requesting subsequent changes. */
    val nextSequence: Long,
    /** Whether more changes are available beyond this page. */
    val hasMore: Boolean,
    /** Whether the client must reload a snapshot rather than continue from its cursor. */
    val resyncRequired: Boolean = false,
    /** Explanation for requesting a fresh snapshot, when applicable. */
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
    /** Positional index within the containing snapshot. */
    val index: Int,
    /** Figure kind used by the client to select a renderer. */
    val type: String,
    /** Horizontal position of the figure in canvas coordinates. */
    val x: Double,
    /** Vertical position of the figure in canvas coordinates. */
    val y: Double,
    /** Width of the figure in canvas units. */
    val width: Double,
    /** Height of the figure in canvas units. */
    val height: Double,
    /** Kind-specific payload, such as text to render or an image reference. */
    val content: String = "",
    /** Primary rendering color for the figure kind. */
    val color: String = "",
    /** Thickness of the figure's stroke in canvas units. */
    val strokeWidth: Double = 1.0,
    /** Figure vertices or freehand samples used to draw its geometry. */
    val points: List<CanvasPoint> = emptyList(),
    /** Explicit outline color when the figure has one. */
    val strokeColor: String? = null,
    /** Rotation applied when presenting the figure. */
    val rotation: Double = 0.0,
    /** Optional bend in a connector's path. */
    val bend: CanvasPoint? = null,
    /** Mind-map identity for figures that belong to a semantic map. */
    val mindMapId: String? = null,
    /** Identity of the semantic node represented by the figure, when applicable. */
    val mindMapNodeId: String? = null,
    /** Presentation role of the figure within its mind map. */
    val mindMapRole: String? = null,
    /** Stable figure identifier that survives reordering. */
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
    /** Horizontal coordinate of the sample. */
    val x: Double,
    /** Vertical coordinate of the sample. */
    val y: Double,
)

/** Reference to a persisted editable canvas document. */
@Serializable
data class CanvasDocumentReference(
    /** Stable identity used to reopen the saved document. */
    val id: String,
    /** Location of the saved document relative to the workspace root. */
    val relativePath: String,
    /** Media type of the persisted editable document. */
    val mimeType: String,
    /** SHA-256 digest of the saved document bytes. */
    val sha256: String,
)

/** Encoded image produced by a canvas capture operation. */
@Serializable
data class CanvasImageSnapshot(
    /** Image encoding used by the capture operation. */
    val format: String,
    /** Media type corresponding to the encoded image. */
    val mimeType: String,
    /** Encoded image payload, not raw canvas geometry. */
    val bytes: ByteArray,
    /** Pixel width of the captured image. */
    val width: Int,
    /** Pixel height of the captured image. */
    val height: Int,
)
