package de.heckenmann.visualagent.protocol

import kotlinx.serialization.Serializable

/** Ordered presentation request delivered with the canvas snapshot. */
@Serializable
data class CanvasViewRequest(
    val sequence: Long,
    val action: String,
    val deltaX: Double,
    val deltaY: Double,
)

/** A desktop gesture applied as a unit against one observed canvas revision. */
@Serializable
data class CanvasEdit(
    val revision: Long,
    val selection: Set<Int> = emptySet(),
    val transforms: List<CanvasFigureTransform> = emptyList(),
    val deleteSelection: Boolean = false,
    val documentId: String? = null,
    val selectionIds: Set<String> = emptySet(),
    val styleChanges: List<CanvasFigureStyleEdit> = emptyList(),
    val stackingAction: CanvasStackingAction? = null,
    val layerMove: CanvasLayerMove? = null,
    val nameChanges: List<CanvasFigureNameEdit> = emptyList(),
    val textChanges: List<CanvasFigureTextEdit> = emptyList(),
    val selectionOperation: CanvasSelectionOperation? = null,
)

/** A revision-bound operation over the selected ordinary figures. */
@Serializable
data class CanvasSelectionOperation(
    val action: CanvasSelectionAction,
    /** Explicit gap for distribution; null evenly distributes between the outer bounds. */
    val spacing: Double? = null,
    /** Selected reference figure for matchWidth or matchHeight. */
    val referenceFigureId: String? = null,
    val offsetX: Double = 16.0,
    val offsetY: Double = 16.0,
)

/** Operations that arrange, resize, group, or duplicate the selected canvas figures. */
@Serializable
enum class CanvasSelectionAction {
    ALIGN_LEFT,
    ALIGN_HORIZONTAL_CENTER,
    ALIGN_RIGHT,
    ALIGN_TOP,
    ALIGN_VERTICAL_CENTER,
    ALIGN_BOTTOM,
    DISTRIBUTE_HORIZONTAL,
    DISTRIBUTE_VERTICAL,
    MATCH_WIDTH,
    MATCH_HEIGHT,
    GROUP,
    UNGROUP,
    DUPLICATE,
}

/** Replaces the text content of one stable text figure or mind-map node. */
@Serializable
data class CanvasFigureTextEdit(
    val figureId: String,
    val text: String,
)

/** Moves selected figures immediately in front of one stable layer in front-to-back order. */
@Serializable
data class CanvasLayerMove(
    /** Null places the selection at the back of the drawing. */
    val beforeFigureId: String? = null,
)

/** Geometry of one existing figure, with points relative to its origin. */
@Serializable
data class CanvasFigureTransform(
    val index: Int = -1,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val points: List<CanvasPoint> = emptyList(),
    val rotation: Double = 0.0,
    val bend: CanvasPoint? = null,
    val figureId: String? = null,
    /** Stable ID of the figure attached to this arrow's start endpoint. */
    val startBinding: String? = null,
    /** Stable ID of the figure attached to this arrow's end endpoint. */
    val endBinding: String? = null,
    /** Whether binding values, including explicit nulls, replace the current bindings. */
    val updateBindings: Boolean = false,
    /** Optional stroke pattern update for line and arrow figures. */
    val strokeStyle: String? = null,
)

/** Supported order changes, applied while preserving selected objects' relative order. */
@Serializable
enum class CanvasStackingAction {
    BRING_FORWARD,
    SEND_BACKWARD,
    BRING_TO_FRONT,
    SEND_TO_BACK,
}

/** Changes the effective color and/or outline of one stable figure. */
@Serializable
data class CanvasFigureStyleEdit(
    val figureId: String,
    val color: String? = null,
    val strokeColor: String? = null,
    val updateStrokeColor: Boolean = false,
)

/** Sets or clears the presentation-only name of one stable figure. */
@Serializable
data class CanvasFigureNameEdit(
    val figureId: String,
    val displayName: String? = null,
)

/** Last applied desktop camera and presentation state for a server-issued document generation. */
@Serializable
data class CanvasViewState(
    val generation: Long,
    val appliedSequence: Long,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val gridVisible: Boolean,
    val mode: String,
    /** Measured desktop surface in physical pixels. */
    val surfaceWidth: Int = 0,
    val surfaceHeight: Int = 0,
    /** False after the canvas panel is no longer presenting this document. */
    val visible: Boolean? = null,
)
