/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import kotlinx.serialization.Serializable

/** Optional limits for one read-only layout validation request. */
@Serializable
data class CanvasLayoutValidationRequest(
    /** Revision the caller expects to inspect; null skips the revision check. */
    val expectedRevision: Long? = null,
    /** Document the caller expects to inspect; null uses the current document. */
    val documentId: String? = null,
    /** Figure and region filters; null checks the full canvas within the scan budget. */
    val scope: CanvasLayoutScope? = null,
    /** Minimum gap in canvas units used for spacing advisories. */
    val minimumSpacing: Double = 12.0,
)

/** Restricts validation to stable figure IDs and/or a canvas-space region. */
@Serializable
data class CanvasLayoutScope(
    /** IDs to focus on; pair checks can include another figure in the region. */
    val figureIds: Set<String>? = null,
    /** Canvas-space area used for filtering and clipping checks. */
    val region: CanvasLayoutBounds? = null,
) {
    init {
        require(figureIds == null || figureIds.size <= 100) { "Layout scope can include at most 100 figure IDs." }
        require(figureIds.orEmpty().all { it.isNotBlank() && it.length <= 256 }) { "Layout scope figure IDs must be 1–256 characters." }
    }
}

/** Axis-aligned bounds in canvas units. */
@Serializable
data class CanvasLayoutBounds(
    /** Left edge in canvas coordinates. */
    val x: Double,
    /** Top edge in canvas coordinates. */
    val y: Double,
    /** Positive horizontal span in canvas units. */
    val width: Double,
    /** Positive vertical span in canvas units. */
    val height: Double,
) {
    init {
        require(listOf(x, y, width, height).all { it.isFinite() && kotlin.math.abs(it) <= 1_000_000_000.0 }) {
            "Layout bounds must be finite and within 1,000,000,000 canvas units."
        }
        require(width > 0.0 && height > 0.0) { "Layout bounds must have positive dimensions." }
    }
}

/** Bounded findings for one immutable canvas revision. */
@Serializable
data class CanvasLayoutValidationReport(
    /** Stable identifier of the canvas snapshot that was checked. */
    val documentId: String,
    /** Revision of the immutable snapshot used to compute these findings. */
    val revision: Long,
    /** Whether the figure, text-measurement, and finding budgets were sufficient. */
    val complete: Boolean,
    /** Number of figures retained after applying the scan limit and region filter. */
    val scannedFigureCount: Int,
    /** Number of figures in the full snapshot, before any filtering or scan limit. */
    val totalFigureCount: Int,
    /** Findings sorted by rule and ID, capped by the output budget. */
    val findings: List<CanvasLayoutFinding>,
    /** Distinct reason codes for skipped or inconclusive checks. */
    val skippedChecks: List<String>,
)

/** One actionable or advisory layout observation with its measured geometry. */
@Serializable
data class CanvasLayoutFinding(
    /** Stable identifier for deduplicating this finding within a report. */
    val id: String,
    /** Machine-readable name of the check that produced the finding. */
    val rule: String,
    /** Reported level, such as warning, advisory, or unknown. */
    val severity: String,
    /** Identifiers of the figures involved in this observation. */
    val figureIds: List<String>,
    /** Observed metric in rule-specific units; null when it could not be measured. */
    val measuredValue: Double? = null,
    /** Rule-specific comparison value, or null if the check has no numeric threshold. */
    val threshold: Double? = null,
    /** Canvas-space bounds highlighting the area involved in the finding. */
    val region: CanvasLayoutBounds,
    /** Human-readable guidance on how to address or investigate the observation. */
    val suggestion: String,
)
