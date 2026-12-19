/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Ordered presentation request delivered with the canvas snapshot. */
@Serializable
data class CanvasViewRequest(
    /** Sequence number used to order presentation requests. */
    val sequence: Long,
    /** Presentation action for the client to apply. */
    val action: String,
    /** Requested horizontal offset change for a relative view action. */
    val deltaX: Double,
    /** Requested vertical offset change for a relative view action. */
    val deltaY: Double,
)

/** A desktop gesture applied as a unit against one observed canvas revision. */
@Serializable
data class CanvasEdit(
    /** Snapshot revision the gestures were based on. */
    val revision: Long,
    /** Positional indices of the selected figures in that snapshot. */
    val selection: Set<Int> = emptySet(),
    /** Geometry updates for the existing figures involved in the gesture. */
    val transforms: List<CanvasFigureTransform> = emptyList(),
    /** Removes the selected figures when the edit is applied. */
    val deleteSelection: Boolean = false,
    /** Document to which the gesture belongs, when the caller identifies it. */
    val documentId: String? = null,
    /** Stable figure IDs for selection without relying on list positions. */
    val selectionIds: Set<String> = emptySet(),
    /** Appearance changes to apply to individual figures. */
    val styleChanges: List<CanvasFigureStyleEdit> = emptyList(),
    /** Relative order change for the selected figures, when requested. */
    val stackingAction: CanvasStackingAction? = null,
    /** Target layer for moving the selected figures, when requested. */
    val layerMove: CanvasLayerMove? = null,
    /** Updates to figure display names. */
    val nameChanges: List<CanvasFigureNameEdit> = emptyList(),
    /** Replacements for text on figures or mind-map nodes. */
    val textChanges: List<CanvasFigureTextEdit> = emptyList(),
    /** Arrangement, grouping, or duplication to run on the selection. */
    val selectionOperation: CanvasSelectionOperation? = null,
)

/** A revision-bound operation over the selected ordinary figures. */
@Serializable
data class CanvasSelectionOperation(
    /** Operation to perform on the currently selected figures. */
    val action: CanvasSelectionAction,
    /** Explicit gap for distribution; null evenly distributes between the outer bounds. */
    val spacing: Double? = null,
    /** Selected reference figure for matchWidth or matchHeight. */
    val referenceFigureId: String? = null,
    /** Horizontal displacement to give the duplicated figures. */
    val offsetX: Double = 16.0,
    /** Vertical displacement to give the duplicated figures. */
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
    /** Stable ID of the figure or mind-map node whose text is replaced. */
    val figureId: String,
    /** Replacement text content. */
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
    /** Positional lookup for callers without a stable ID; negative means unspecified. */
    val index: Int = -1,
    /** Horizontal position of the transformed figure's origin. */
    val x: Double,
    /** Vertical position of the transformed figure's origin. */
    val y: Double,
    /** Horizontal extent of the transformed figure. */
    val width: Double,
    /** Vertical extent of the transformed figure. */
    val height: Double,
    /** Transformed vertices expressed relative to the figure's origin. */
    val points: List<CanvasPoint> = emptyList(),
    /** Rotation to apply to the figure. */
    val rotation: Double = 0.0,
    /** Optional bend point for a connector whose geometry is being edited. */
    val bend: CanvasPoint? = null,
    /** Stable ID for looking up the transformed figure independently of its position. */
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
    /** Stable ID of the figure whose appearance is updated. */
    val figureId: String,
    /** New primary color, or null to leave it unchanged. */
    val color: String? = null,
    /** Requested outline color; a null combined with an explicit update clears it. */
    val strokeColor: String? = null,
    /** Distinguishes replacing or clearing the outline from leaving it unchanged. */
    val updateStrokeColor: Boolean = false,
)

/** Sets or clears the presentation-only name of one stable figure. */
@Serializable
data class CanvasFigureNameEdit(
    /** Stable ID of the figure whose presentation label changes. */
    val figureId: String,
    /** New presentation label, or null to clear the existing one. */
    val displayName: String? = null,
)

/** Last applied desktop camera and presentation state for a server-issued document generation. */
@Serializable
data class CanvasViewState(
    /** Server-issued document generation associated with this view state. */
    val generation: Long,
    /** Sequence number of the latest presentation request already applied. */
    val appliedSequence: Long,
    /** Current zoom multiplier of the desktop canvas. */
    val scale: Float,
    /** Current horizontal offset of the desktop camera. */
    val offsetX: Float,
    /** Current vertical offset of the desktop camera. */
    val offsetY: Float,
    /** Whether the desktop canvas currently shows its grid. */
    val gridVisible: Boolean,
    /** Current desktop canvas interaction mode. */
    val mode: String,
    /** Measured desktop surface in physical pixels. */
    val surfaceWidth: Int = 0,
    /** Measured desktop surface height in physical pixels. */
    val surfaceHeight: Int = 0,
    /** False after the canvas panel is no longer presenting this document. */
    val visible: Boolean? = null,
)
