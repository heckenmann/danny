/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** Renders bounded, server-owned canvas snapshots with Skia's AWT-free CPU raster API. */
object CanvasPngRenderer {
    /** Renders actual figure content; image bytes must come from an authorized managed-file resolver. */
    fun render(
        snapshot: CanvasSnapshot,
        width: Int,
        height: Int,
        imageBytes: (String) -> ByteArray = { throw IllegalArgumentException("No managed image resolver was supplied") },
    ): ByteArray {
        CanvasCaptureLimits.validateSize(width, height)
        val frame = CanvasCaptureLimits.frame(snapshot)
        return render(snapshot, width, height, frame.dx, frame.dy, imageBytes)
    }

    /** Renders a bounded crop in the full capture's pixel coordinate space. */
    fun renderRegion(
        snapshot: CanvasSnapshot,
        region: CanvasPreviewRegion,
        imageBytes: (String) -> ByteArray = { throw IllegalArgumentException("No managed image resolver was supplied") },
    ): ByteArray {
        require(region.x.isFinite() && region.y.isFinite() && region.width.isFinite() && region.height.isFinite()) {
            "Preview region values must be finite"
        }
        require(region.width > 0 && region.height > 0) { "Preview region dimensions must be positive" }
        val width = kotlin.math.ceil(region.width).toInt()
        val height = kotlin.math.ceil(region.height).toInt()
        CanvasCaptureLimits.validateSize(width, height)
        val frame = CanvasCaptureLimits.frame(snapshot)
        return render(snapshot, width, height, frame.dx - region.x.toFloat(), frame.dy - region.y.toFloat(), imageBytes)
    }

    private fun render(
        snapshot: CanvasSnapshot,
        width: Int,
        height: Int,
        dx: Float,
        dy: Float,
        imageBytes: (String) -> ByteArray,
    ): ByteArray =
        Surface.makeRasterN32Premul(width, height).use { surface ->
            surface.canvas.clear(0xFF191A21.toInt())
            surface.canvas.translate(dx, dy)
            snapshot.figures.forEach { drawFigure(surface.canvas, it, imageBytes) }
            surface.makeImageSnapshot().use { image ->
                checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { it.bytes }
            }
        }

    private fun drawFigure(
        canvas: Canvas,
        figure: CanvasFigureSnapshot,
        imageBytes: (String) -> ByteArray,
    ) {
        val bounds = Rect.makeXYWH(figure.x.toFloat(), figure.y.toFloat(), figure.width.toFloat(), figure.height.toFloat())
        canvas.save()
        try {
            canvas.rotate(figure.rotation.toFloat(), bounds.left + bounds.width / 2, bounds.top + bounds.height / 2)
            drawContent(canvas, figure, bounds, imageBytes)
        } finally {
            canvas.restore()
        }
    }

    private fun drawContent(
        canvas: Canvas,
        figure: CanvasFigureSnapshot,
        bounds: Rect,
        imageBytes: (String) -> ByteArray,
    ) {
        Paint().use { paint ->
            paint.isAntiAlias = true
            paint.color = parseHexColor(figure.color) ?: defaultColor(figure.type)
            paint.strokeWidth = figure.strokeWidth.toFloat().coerceAtLeast(1f)
            when (figure.type) {
                "circle" -> {
                    canvas.drawOval(bounds, paint)
                    figure.strokeColor?.let(::parseHexColor)?.let {
                        paint.color = it
                        paint.mode = PaintMode.STROKE
                        canvas.drawOval(bounds, paint)
                    }
                }
                "line", "arrow" -> drawSegment(canvas, figure, bounds, paint)
                "stroke" ->
                    figure.points.zipWithNext().forEach { (start, end) ->
                        canvas.drawLine(
                            (figure.x + start.x).toFloat(),
                            (figure.y + start.y).toFloat(),
                            (figure.x + end.x).toFloat(),
                            (figure.y + end.y).toFloat(),
                            paint,
                        )
                    }
                "text" -> CanvasTextRasterizer.draw(canvas, figure.content, bounds, paint.color)
                "image" -> CanvasImageRasterizer.draw(canvas, figure.content, bounds, imageBytes)
                else -> {
                    canvas.drawRect(bounds, paint)
                    figure.strokeColor?.let(::parseHexColor)?.let {
                        paint.color = it
                        paint.mode = PaintMode.STROKE
                        canvas.drawRect(bounds, paint)
                    }
                }
            }
        }
    }

    private fun drawSegment(
        canvas: Canvas,
        figure: CanvasFigureSnapshot,
        bounds: Rect,
        paint: Paint,
    ) {
        val start = figure.points.firstOrNull() ?: CanvasPoint(0.0, 0.0)
        val end = figure.points.lastOrNull() ?: CanvasPoint(figure.width, figure.height)
        val x1 = bounds.left + start.x.toFloat()
        val y1 = bounds.top + start.y.toFloat()
        val x2 = bounds.left + end.x.toFloat()
        val y2 = bounds.top + end.y.toFloat()
        val bend = figure.bend
        val controlX = (x1 + x2) / 2 + (bend?.x?.toFloat() ?: 0f)
        val controlY = (y1 + y2) / 2 + (bend?.y?.toFloat() ?: 0f)
        val curve =
            List(33) { index ->
                val t = index / 32f
                val inverse = 1 - t
                (inverse * inverse * x1 + 2 * inverse * t * controlX + t * t * x2) to
                    (inverse * inverse * y1 + 2 * inverse * t * controlY + t * t * y2)
            }
        if (figure.strokeStyle == "solid") {
            paint.mode = PaintMode.STROKE
            PathBuilder().use { builder ->
                builder.moveTo(x1, y1)
                bend?.let { builder.quadTo(controlX, controlY, x2, y2) } ?: builder.lineTo(x2, y2)
                builder.detach().use { canvas.drawPath(it, paint) }
            }
        } else {
            val stroke = figure.strokeWidth.toFloat().coerceAtLeast(1f)
            val dash = if (figure.strokeStyle == "dotted") stroke * 0.6f else stroke * 4f
            val gap = if (figure.strokeStyle == "dotted") stroke * 1.8f else dash * 0.75f
            val period = dash + gap
            paint.mode = PaintMode.STROKE
            var distance = 0f
            curve.zipWithNext().forEach { (start, end) ->
                val dx = end.first - start.first
                val dy = end.second - start.second
                val segmentLength = kotlin.math.sqrt(dx * dx + dy * dy)
                var segmentOffset = 0f
                while (segmentOffset < segmentLength) {
                    val phase = distance % period
                    val drawing = phase < dash
                    val step = minOf(if (drawing) dash - phase else period - phase, segmentLength - segmentOffset)
                    if (drawing) {
                        val from = segmentOffset / segmentLength
                        val to = (segmentOffset + step) / segmentLength
                        canvas.drawLine(
                            start.first + dx * from,
                            start.second + dy * from,
                            start.first + dx * to,
                            start.second + dy * to,
                            paint,
                        )
                    }
                    val safeStep = step.coerceAtLeast(0.001f)
                    segmentOffset += safeStep
                    distance += safeStep
                }
            }
        }
        if (figure.type == "arrow") {
            var dx = x2 - controlX
            var dy = y2 - controlY
            if (dx == 0f && dy == 0f) {
                dx = x2 - x1
                dy = y2 - y1
            }
            val headLength = maxOf(8f, figure.strokeWidth.toFloat() * 4f)
            val angle = kotlin.math.atan2(dy, dx)
            val spread = 0.48f
            canvas.drawLine(
                x2,
                y2,
                x2 - headLength * kotlin.math.cos(angle - spread),
                y2 - headLength * kotlin.math.sin(angle - spread),
                paint,
            )
            canvas.drawLine(
                x2,
                y2,
                x2 - headLength * kotlin.math.cos(angle + spread),
                y2 - headLength * kotlin.math.sin(angle + spread),
                paint,
            )
        }
    }

    private fun defaultColor(type: String): Int =
        when (type) {
            "circle" -> 0xFFFF79C6.toInt()
            "line" -> 0xFF8BE9FD.toInt()
            "stroke" -> 0xFFF8F8F2.toInt()
            "text" -> 0xFFFFB86C.toInt()
            else -> 0xFF50FA7B.toInt()
        }
}
