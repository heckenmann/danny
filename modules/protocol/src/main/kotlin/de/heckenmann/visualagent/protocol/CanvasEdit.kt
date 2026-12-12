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
    val selection: Set<Int>,
    val transforms: List<CanvasFigureTransform> = emptyList(),
    val deleteSelection: Boolean = false,
)

/** Geometry of one existing figure, with points relative to its origin. */
@Serializable
data class CanvasFigureTransform(
    val index: Int,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val points: List<CanvasPoint> = emptyList(),
    val rotation: Double = 0.0,
    val bend: CanvasPoint? = null,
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
)
