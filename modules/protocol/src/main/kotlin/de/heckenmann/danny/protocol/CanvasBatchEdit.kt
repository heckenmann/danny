/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** A bounded sequence of document edits committed as one revision and undo step. */
@Serializable
data class CanvasBatchEdit(
    /** Document revision observed before submitting the batch. */
    val revision: Long,
    /** Identifier of the canvas document to edit. */
    val documentId: String,
    /** Edits in execution order; later operations may refer to earlier additions. */
    val operations: List<CanvasBatchOperation>,
)

/** One allowlisted document operation; optional fields are validated against [action]. */
@Serializable
data class CanvasBatchOperation(
    /** Operation name that determines which other fields are allowed. */
    val action: String,
    /** Batch-scoped name for an added figure so later operations can reference it. */
    val localId: String? = null,
    /** Identifier of a figure that already exists in the document. */
    val figureId: String? = null,
    /** Batch-scoped reference to a figure added by an earlier operation. */
    val localRef: String? = null,
    /** Horizontal position in canvas coordinates for operations that place a figure. */
    val x: Double? = null,
    /** Vertical position in canvas coordinates for operations that place a figure. */
    val y: Double? = null,
    /** Horizontal extent for a figure operation that takes bounding dimensions. */
    val width: Double? = null,
    /** Vertical extent for a figure operation that takes bounding dimensions. */
    val height: Double? = null,
    /** Horizontal coordinate of the circle center. */
    val centerX: Double? = null,
    /** Vertical coordinate of the circle center. */
    val centerY: Double? = null,
    /** Distance from the circle center to its edge in canvas units. */
    val radius: Double? = null,
    /** Horizontal coordinate of the first line endpoint. */
    val x1: Double? = null,
    /** Vertical coordinate of the first line endpoint. */
    val y1: Double? = null,
    /** Horizontal coordinate of the second line endpoint. */
    val x2: Double? = null,
    /** Vertical coordinate of the second line endpoint. */
    val y2: Double? = null,
    /** Signed horizontal displacement for a move operation. */
    val deltaX: Double? = null,
    /** Signed vertical displacement for a move operation. */
    val deltaY: Double? = null,
    /** Content to place in a text figure or assign to existing text. */
    val text: String? = null,
    /** Primary color supplied by operations that use one color. */
    val color: String? = null,
    /** Interior color for a figure that supports fills. */
    val fillColor: String? = null,
    /** Outline color for a figure that supports strokes. */
    val strokeColor: String? = null,
    /** Requested outline thickness for a stroked figure. */
    val strokeWidth: Double? = null,
    /** Ordered canvas vertices for an operation that accepts a point list. */
    val points: List<CanvasPoint>? = null,
    /** Explicitly removes an existing outline instead of leaving it unchanged. */
    val clearStroke: Boolean = false,
    /** Requested change to the figure's stacking order. */
    val stackingAction: String? = null,
)
