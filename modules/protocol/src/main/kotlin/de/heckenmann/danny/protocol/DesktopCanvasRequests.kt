/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Typed arguments of the canvas drawText RPC. */
@Serializable
data class CanvasTextInput(
    /** Text to render in the new editable figure. */
    val text: String,
    /** Horizontal placement in canvas coordinates. */
    val x: Double,
    /** Vertical placement in canvas coordinates. */
    val y: Double,
    /** Color used to render the text. */
    val color: String,
)

/** Typed arguments of the canvas drawRect RPC. */
@Serializable
data class CanvasRectangleInput(
    /** Horizontal placement of the new rectangle. */
    val x: Double,
    /** Vertical placement of the new rectangle. */
    val y: Double,
    /** Horizontal extent of the rectangle in canvas units. */
    val width: Double,
    /** Vertical extent of the rectangle in canvas units. */
    val height: Double,
    /** Color used inside the rectangle. */
    val fillColor: String,
    /** Optional outline color for the rectangle. */
    val strokeColor: String?,
)

/** Typed arguments of the canvas drawLine RPC. */
@Serializable
data class CanvasLineInput(
    /** Horizontal coordinate of the line's first endpoint. */
    val x1: Double,
    /** Vertical coordinate of the line's first endpoint. */
    val y1: Double,
    /** Horizontal coordinate of the line's second endpoint. */
    val x2: Double,
    /** Vertical coordinate of the line's second endpoint. */
    val y2: Double,
    /** Color used to draw the line. */
    val color: String,
    /** Thickness of the line, not its horizontal extent. */
    val width: Double,
)

/** Typed arguments of the canvas drawStroke RPC. */
@Serializable
data class CanvasStrokeInput(
    /** Ordered samples that define the freehand stroke. */
    val points: List<CanvasPoint>,
    /** Color used to render the freehand stroke. */
    val color: String,
    /** Thickness of the freehand stroke. */
    val width: Double,
    /** Canvas revision observed when the stroke gesture began. */
    val expectedRevision: Long,
)

/** Typed arguments of the canvas drawCircle RPC. */
@Serializable
data class CanvasCircleInput(
    /** Horizontal coordinate of the circle's center. */
    val centerX: Double,
    /** Vertical coordinate of the circle's center. */
    val centerY: Double,
    /** Distance from the center to the circumference in canvas units. */
    val radius: Double,
    /** Color used inside the circle. */
    val fillColor: String,
)

/** Typed arguments of the canvas moveFigure RPC. */
@Serializable
data class CanvasMoveInput(
    /** Index of the figure to move in the canvas snapshot. */
    val index: Int,
    /** Signed horizontal displacement of the figure. */
    val deltaX: Double,
    /** Signed vertical displacement of the figure. */
    val deltaY: Double,
)

/** Typed arguments of the canvas resizeFigure RPC. */
@Serializable
data class CanvasResizeInput(
    /** Index of the figure to resize in the canvas snapshot. */
    val index: Int,
    /** Requested horizontal extent after resizing. */
    val width: Double,
    /** Requested vertical extent after resizing. */
    val height: Double,
)

/** Typed arguments of the canvas openDocument RPC. */
@Serializable
data class CanvasOpenInput(
    /** Stable document identity when opening by ID. */
    val id: String?,
    /** Workspace-relative location when opening by path. */
    val path: String?,
)
