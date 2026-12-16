package de.heckenmann.visualagent.protocol

import kotlinx.serialization.Serializable

/** A bounded sequence of document edits committed as one revision and undo step. */
@Serializable
data class CanvasBatchEdit(
    val revision: Long,
    val documentId: String,
    val operations: List<CanvasBatchOperation>,
)

/** One allowlisted document operation; optional fields are validated against [action]. */
@Serializable
data class CanvasBatchOperation(
    val action: String,
    val localId: String? = null,
    val figureId: String? = null,
    val localRef: String? = null,
    val x: Double? = null,
    val y: Double? = null,
    val width: Double? = null,
    val height: Double? = null,
    val centerX: Double? = null,
    val centerY: Double? = null,
    val radius: Double? = null,
    val x1: Double? = null,
    val y1: Double? = null,
    val x2: Double? = null,
    val y2: Double? = null,
    val deltaX: Double? = null,
    val deltaY: Double? = null,
    val text: String? = null,
    val color: String? = null,
    val fillColor: String? = null,
    val strokeColor: String? = null,
    val strokeWidth: Double? = null,
    val points: List<CanvasPoint>? = null,
    val clearStroke: Boolean = false,
    val stackingAction: String? = null,
)
