/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Canvas operations needed by the canvas tool. JSON results preserve the public canvas schema. */
interface CanvasToolPort {
    /** Serializes the current canvas snapshot. */
    fun snapshot(): String

    /** Reads bounded committed changes after a document-scoped sequence cursor. */
    fun changesSince(
        documentId: String,
        afterSequence: Long,
        limit: Int,
    ): String = throw UnsupportedOperationException("Canvas change history is not available")

    /** Runs read-only layout diagnostics against the current revision. */
    fun validateLayout(requestJson: String): String = throw UnsupportedOperationException("Canvas layout diagnostics are not available")

    /** Measures bounded text with the renderer's default font fallback and metrics. */
    fun measureText(
        text: String,
        width: Double?,
        fontSize: Double,
    ): String = throw UnsupportedOperationException("Canvas text measurement is not available")

    /** Applies undo or redo to shared document history. */
    fun history(redo: Boolean): String

    /** Applies one revision-checked desktop geometry edit. */
    fun applyEdit(json: String): String

    /** Applies a revision-checked atomic batch and returns its resulting snapshot. */
    fun applyBatch(json: String): String

    /** Writes a PNG to the managed canvas directory. */
    fun exportPng(name: String): String

    /** Queues a view change for observing desktop sessions. */
    fun changeView(
        action: String,
        deltaX: Double,
        deltaY: Double,
    ): String

    /** Clears and serializes the canvas. */
    fun clear(): String

    /** Applies one semantic mind-map operation and serializes the updated canvas snapshot. */
    fun applyMindMapCommand(commandJson: String): String = throw UnsupportedOperationException("Canvas mind maps are not available")

    /** Draws text. */
    fun drawText(
        text: String,
        x: Double,
        y: Double,
        color: String,
    ): String

    /** Draws a rectangle. */
    fun drawRect(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        fillColor: String,
        strokeColor: String?,
    ): String

    /** Draws a line. */
    fun drawLine(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        color: String,
        width: Double,
    ): String

    /** Creates, connects, reconnects or detaches a connector. */
    fun applyConnectorEdit(json: String): String = throw UnsupportedOperationException("Canvas connectors are not available")

    /** Draws a freehand stroke. */
    fun drawStroke(
        points: List<ToolCanvasPoint>,
        color: String,
        width: Double,
    ): String

    /** Draws a circle. */
    fun drawCircle(
        centerX: Double,
        centerY: Double,
        radius: Double,
        fillColor: String,
    ): String

    /** Imports model-provided SVG or one managed workspace SVG as editable figures. */
    fun importSvg(
        svg: String?,
        id: String?,
        path: String?,
    ): String = throw UnsupportedOperationException("Canvas SVG import is not available")

    /** Inserts a registered managed-workspace image addressed by ID or relative path. */
    fun insertImage(
        id: String?,
        path: String?,
    ): String

    /** Selects figure indices. */
    fun select(indices: Set<Int>): String

    /** Selects at a coordinate. */
    fun selectAt(
        x: Double,
        y: Double,
    ): String

    /** Moves a figure. */
    fun moveFigure(
        index: Int,
        deltaX: Double,
        deltaY: Double,
    ): String

    /** Resizes a figure. */
    fun resizeFigure(
        index: Int,
        width: Double,
        height: Double,
    ): String

    /** Deletes selected figures. */
    fun deleteSelectedFigures(): String

    /** Saves an editable document. */
    fun saveDocument(name: String): String

    /** Opens an editable document. */
    fun openDocument(
        id: String?,
        path: String?,
    ): String

    /** Captures an immutable image. */
    fun captureImage(format: String): ToolCanvasImage

    /** Captures a revision-checked, optionally cropped image without storing it. */
    fun inspectPreview(
        expectedRevision: Long?,
        region: ToolCanvasRegion?,
    ): ToolCanvasPreview

    /** Persists a captured image in conversation history. */
    fun saveCapture(
        sessionId: String,
        image: ToolCanvasImage,
        requestId: String? = null,
    ): String
}

/** Canvas point crossing the application port. */
data class ToolCanvasPoint(
    /** Horizontal coordinate of the point in canvas space. */
    val x: Double,
    /** Vertical coordinate of the point in canvas space. */
    val y: Double,
)

/** Immutable canvas image crossing the application port. */
data class ToolCanvasImage(
    /** Encoding name for the captured image. */
    val format: String,
    /** Media type corresponding to the image's encoding. */
    val mimeType: String,
    /** Encoded image data returned by the canvas capture. */
    val bytes: ByteArray,
    /** Width of the encoded image in pixels. */
    val width: Int,
    /** Height of the encoded image in pixels. */
    val height: Int,
)

/** Crop in the full capture's pixel coordinate space. */
data class ToolCanvasRegion(
    /** Horizontal start of the crop in full-capture pixels. */
    val x: Double,
    /** Vertical start of the crop in full-capture pixels. */
    val y: Double,
    /** Horizontal extent of the crop in full-capture pixels. */
    val width: Double,
    /** Vertical extent of the crop in full-capture pixels. */
    val height: Double,
)

/** Image and source revision produced by a read-only inspection. */
data class ToolCanvasPreview(
    /** Encoded snapshot or cropped preview from the inspection. */
    val image: ToolCanvasImage,
    /** Canvas revision from which the preview was produced. */
    val revision: Long,
    /** Crop used to produce the preview, or null for a full capture. */
    val region: ToolCanvasRegion?,
)
