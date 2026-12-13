package de.heckenmann.visualagent.canvas

import kotlinx.serialization.Serializable

/** Optional limits for one read-only layout validation request. */
@Serializable
data class CanvasLayoutValidationRequest(
    val expectedRevision: Long? = null,
    val documentId: String? = null,
    val scope: CanvasLayoutScope? = null,
    val minimumSpacing: Double = 12.0,
)

/** Restricts validation to stable figure IDs and/or a canvas-space region. */
@Serializable
data class CanvasLayoutScope(
    val figureIds: Set<String>? = null,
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
    val x: Double,
    val y: Double,
    val width: Double,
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
    val documentId: String,
    val revision: Long,
    val complete: Boolean,
    val scannedFigureCount: Int,
    val totalFigureCount: Int,
    val findings: List<CanvasLayoutFinding>,
    val skippedChecks: List<String>,
)

/** One actionable or advisory layout observation with its measured geometry. */
@Serializable
data class CanvasLayoutFinding(
    val id: String,
    val rule: String,
    val severity: String,
    val figureIds: List<String>,
    val measuredValue: Double? = null,
    val threshold: Double? = null,
    val region: CanvasLayoutBounds,
    val suggestion: String,
)
