/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

/** Read-only, deterministic canvas layout checks with a fixed amount of work and output. */
internal object CanvasLayoutValidator {
    private const val MAX_SCANNED_FIGURES = 1_000
    private const val MAX_TEXT_MEASUREMENTS = 200
    private const val MAX_FINDINGS = 100
    private const val MIN_OVERLAP_AREA = 4.0
    private const val TEXT_CONTRAST_THRESHOLD = 4.5

    fun validate(
        snapshot: CanvasSnapshot,
        request: CanvasLayoutValidationRequest,
    ): CanvasLayoutValidationReport {
        request.expectedRevision?.let { expected ->
            require(expected == snapshot.revision) { "Canvas changed; call get before validating this revision." }
        }
        request.documentId?.let { expected ->
            require(expected == snapshot.documentId) { "Canvas document changed; call get before validating this document." }
        }
        require(request.minimumSpacing.isFinite() && request.minimumSpacing in 0.0..1_000.0) {
            "minimumSpacing must be between 0 and 1000 canvas units."
        }
        val scope = request.scope
        val scannedFigures = snapshot.figures.take(MAX_SCANNED_FIGURES)
        val figures =
            scannedFigures.filter { figure ->
                scope?.region?.let {
                    CanvasGeometryBounds(it.x, it.y, it.x + it.width, it.y + it.height)
                        .intersects(figure.layoutBounds())
                } != false
            }
        val bounds = figures.associate { it.id to it.layoutBounds() }
        val focusIds = scope?.figureIds
        if (focusIds != null && snapshot.figureCount <= MAX_SCANNED_FIGURES) {
            val missingIds = focusIds - scannedFigures.map(CanvasFigureSnapshot::id).toSet()
            require(missingIds.isEmpty()) { "Layout scope contains unknown figure IDs." }
        }
        val findings = linkedMapOf<String, CanvasLayoutFinding>()
        val skippedChecks = mutableListOf<String>()
        var textMeasurements = 0

        if (snapshot.figureCount > MAX_SCANNED_FIGURES) skippedChecks += "figureScanBudgetExceeded"
        figures.forEach { figure ->
            if (!isFocused(figure, focusIds)) return@forEach
            val figureBounds = bounds.getValue(figure.id)
            checkClipping(
                figure,
                figureBounds,
                scope?.region?.let { CanvasGeometryBounds(it.x, it.y, it.x + it.width, it.y + it.height) },
                findings,
            )
            if (figure.type == "text") {
                if (textMeasurements < MAX_TEXT_MEASUREMENTS) {
                    checkTextOverflow(figure, figureBounds, findings)
                    textMeasurements++
                } else {
                    skippedChecks += "textMeasurementBudgetExceeded"
                }
                checkContrast(figure, figureBounds, figures, bounds, findings, skippedChecks)
            }
        }

        for (firstIndex in figures.indices) {
            val first = figures[firstIndex]
            val firstBounds = bounds.getValue(first.id)
            for (secondIndex in firstIndex + 1 until figures.size) {
                val second = figures[secondIndex]
                if (!isFocused(first, focusIds) && !isFocused(second, focusIds)) continue
                if (isExpectedRelationship(first, second, firstBounds, bounds.getValue(second.id))) continue
                checkPair(first, second, firstBounds, bounds.getValue(second.id), request.minimumSpacing, findings)
            }
        }

        val ordered = findings.values.sortedWith(compareBy(CanvasLayoutFinding::rule, CanvasLayoutFinding::id))
        if (ordered.size > MAX_FINDINGS) skippedChecks += "findingOutputBudgetExceeded"
        val boundedFindings = ordered.take(MAX_FINDINGS)
        val complete =
            snapshot.figureCount <= MAX_SCANNED_FIGURES &&
                ordered.size <= MAX_FINDINGS &&
                "textMeasurementBudgetExceeded" !in skippedChecks
        return CanvasLayoutValidationReport(
            documentId = snapshot.documentId,
            revision = snapshot.revision,
            complete = complete,
            scannedFigureCount = figures.size,
            totalFigureCount = snapshot.figureCount,
            findings = boundedFindings,
            skippedChecks = skippedChecks.distinct(),
        )
    }

    private fun checkClipping(
        figure: CanvasFigureSnapshot,
        bounds: CanvasGeometryBounds,
        region: CanvasGeometryBounds?,
        findings: MutableMap<String, CanvasLayoutFinding>,
    ) {
        if (region == null || region.contains(bounds)) return
        val visibleArea = bounds.intersection(region)?.area ?: 0.0
        val clippedArea = (bounds.area - visibleArea).coerceAtLeast(0.0)
        findings.add(
            finding(
                rule = "clipping",
                severity = "warning",
                figureIds = listOf(figure.id),
                measuredValue = clippedArea,
                threshold = 0.0,
                region = bounds,
                suggestion = "Move or resize the element so it fits inside the requested region.",
            ),
        )
    }

    private fun checkTextOverflow(
        figure: CanvasFigureSnapshot,
        bounds: CanvasGeometryBounds,
        findings: MutableMap<String, CanvasLayoutFinding>,
    ) {
        if (!figure.width.isFinite() || figure.width <= 0.0 || !figure.height.isFinite() || figure.height <= 0.0) return
        val measurement = CanvasTextRasterizer.measure(figure.content, figure.width)
        val heightOverflow = (measurement.height - figure.height).coerceAtLeast(0.0)
        if (!measurement.exceedsMaxLines && heightOverflow <= 0.5 && measurement.longestLine <= figure.width + 0.5) return
        val overflow = maxOf(heightOverflow, (measurement.longestLine - figure.width).coerceAtLeast(0.0))
        findings.add(
            finding(
                rule = "textOverflow",
                severity = "warning",
                figureIds = listOf(figure.id),
                measuredValue = if (measurement.exceedsMaxLines) maxOf(overflow, 1.0) else overflow,
                threshold = 0.5,
                region = bounds,
                suggestion = "Increase the text box width or height, or shorten the label before export.",
            ),
        )
    }

    private fun checkContrast(
        figure: CanvasFigureSnapshot,
        bounds: CanvasGeometryBounds,
        figures: List<CanvasFigureSnapshot>,
        boundsById: Map<String, CanvasGeometryBounds>,
        findings: MutableMap<String, CanvasLayoutFinding>,
        skippedChecks: MutableList<String>,
    ) {
        val result = CanvasLayoutContrast.inspect(figure, bounds, figures, boundsById)
        when {
            result.ratio != null && result.ratio < TEXT_CONTRAST_THRESHOLD ->
                findings.add(
                    finding(
                        rule = "lowContrast",
                        severity = "warning",
                        figureIds = listOf(figure.id),
                        measuredValue = result.ratio,
                        threshold = TEXT_CONTRAST_THRESHOLD,
                        region = bounds,
                        suggestion = "Choose a text color with at least 4.5:1 contrast against its solid background.",
                    ),
                )
            result.unknownReason != null -> {
                skippedChecks += "contrastUnknown"
                findings.add(
                    finding(
                        rule = "contrastUnknown",
                        severity = "unknown",
                        figureIds = listOf(figure.id),
                        region = bounds,
                        suggestion = "Use a fully covering solid background to measure text contrast.",
                    ),
                )
            }
        }
    }

    private fun checkPair(
        first: CanvasFigureSnapshot,
        second: CanvasFigureSnapshot,
        firstBounds: CanvasGeometryBounds,
        secondBounds: CanvasGeometryBounds,
        minimumSpacing: Double,
        findings: MutableMap<String, CanvasLayoutFinding>,
    ) {
        val overlap = firstBounds.intersection(secondBounds)
        if (overlap != null && overlap.area >= MIN_OVERLAP_AREA) {
            findings.add(
                finding(
                    rule = "overlap",
                    severity = "advisory",
                    figureIds = listOf(first.id, second.id),
                    measuredValue = overlap.area,
                    threshold = MIN_OVERLAP_AREA,
                    region = overlap,
                    suggestion = "Separate the elements or keep the overlap only if the stacking is intentional.",
                ),
            )
            return
        }
        if (overlap == null && minimumSpacing > 0.0) {
            val distance = firstBounds.distanceTo(secondBounds)
            if (distance < minimumSpacing) {
                findings.add(
                    finding(
                        rule = "spacing",
                        severity = "advisory",
                        figureIds = listOf(first.id, second.id),
                        measuredValue = distance,
                        threshold = minimumSpacing,
                        region = union(firstBounds, secondBounds),
                        suggestion = "Increase the gap or adjust minimumSpacing if this proximity is intentional.",
                    ),
                )
            }
        }
    }

    private fun isExpectedRelationship(
        first: CanvasFigureSnapshot,
        second: CanvasFigureSnapshot,
        firstBounds: CanvasGeometryBounds,
        secondBounds: CanvasGeometryBounds,
    ): Boolean {
        if ((first.type == "arrow" && (first.startBinding == second.id || first.endBinding == second.id)) ||
            (second.type == "arrow" && (second.startBinding == first.id || second.endBinding == first.id))
        ) {
            return true
        }
        if (first.mindMapId != null && first.mindMapId == second.mindMapId) {
            if (first.mindMapNodeId == second.mindMapNodeId) return true
            if (first.mindMapRole == "connector" || second.mindMapRole == "connector") return true
        }
        val firstContainsLabel =
            (first.type == "rectangle" || first.type == "rect") &&
                first.index < second.index &&
                second.type == "text" &&
                firstBounds.contains(secondBounds) &&
                sameKnownContainer(first, second)
        val secondContainsLabel =
            (second.type == "rectangle" || second.type == "rect") &&
                second.index < first.index &&
                first.type == "text" &&
                secondBounds.contains(firstBounds) &&
                sameKnownContainer(second, first)
        return firstContainsLabel || secondContainsLabel
    }

    private fun sameKnownContainer(
        container: CanvasFigureSnapshot,
        label: CanvasFigureSnapshot,
    ): Boolean =
        (container.mindMapId == null && label.mindMapId == null) ||
            (container.mindMapId == label.mindMapId && container.mindMapNodeId == label.mindMapNodeId)

    private fun isFocused(
        figure: CanvasFigureSnapshot,
        focusIds: Set<String>?,
    ): Boolean = focusIds == null || figure.id in focusIds

    private fun finding(
        rule: String,
        severity: String,
        figureIds: List<String>,
        region: CanvasGeometryBounds,
        measuredValue: Double? = null,
        threshold: Double? = null,
        suggestion: String,
    ): CanvasLayoutFinding {
        val ids = figureIds.sorted()
        return CanvasLayoutFinding(
            id = "$rule:${ids.joinToString(":")}",
            rule = rule,
            severity = severity,
            figureIds = ids,
            measuredValue = measuredValue,
            threshold = threshold,
            region = region.toLayoutBounds(),
            suggestion = suggestion,
        )
    }

    private fun MutableMap<String, CanvasLayoutFinding>.add(finding: CanvasLayoutFinding) {
        if (finding.id in this || size <= MAX_FINDINGS) putIfAbsent(finding.id, finding)
    }

    private fun union(
        first: CanvasGeometryBounds,
        second: CanvasGeometryBounds,
    ) = CanvasGeometryBounds(
        minOf(first.left, second.left),
        minOf(first.top, second.top),
        maxOf(first.right, second.right),
        maxOf(first.bottom, second.bottom),
    )
}
