/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

/** Captures an immutable canvas revision without changing view, selection, history, or persistence. */
internal object CanvasPreviewCapture {
    fun capture(
        snapshot: CanvasSnapshot,
        expectedRevision: Long?,
        region: CanvasPreviewRegion?,
        imageBytes: (String) -> ByteArray,
    ): CanvasPreviewSnapshot {
        require(expectedRevision == null || expectedRevision == snapshot.revision) {
            "Canvas changed before the requested preview could be rendered; inspect the latest revision and retry."
        }
        val (canvasWidth, canvasHeight) = CanvasCaptureLimits.dimensions(snapshot)
        validateRegion(region, canvasWidth, canvasHeight)
        val width = region?.let { kotlin.math.ceil(it.width).toInt() } ?: canvasWidth
        val height = region?.let { kotlin.math.ceil(it.height).toInt() } ?: canvasHeight
        val bytes =
            if (region == null) {
                CanvasPngRenderer.render(snapshot, width, height, imageBytes)
            } else {
                CanvasPngRenderer.renderRegion(snapshot, region, imageBytes)
            }
        require(bytes.size <= CanvasCaptureLimits.MAX_IMAGE_BYTES) {
            "Canvas preview exceeds the ${CanvasCaptureLimits.MAX_IMAGE_BYTES}-byte image limit. Request a smaller crop."
        }
        return CanvasPreviewSnapshot(CanvasImageSnapshot("png", "image/png", bytes, width, height), snapshot.revision, region)
    }

    private fun validateRegion(
        region: CanvasPreviewRegion?,
        canvasWidth: Int,
        canvasHeight: Int,
    ) {
        if (region == null) return
        require(region.x.isFinite() && region.y.isFinite() && region.width.isFinite() && region.height.isFinite()) {
            "Preview region values must be finite."
        }
        require(region.width > 0 && region.height > 0) { "Preview region dimensions must be positive." }
        require(
            region.x >= 0 &&
                region.y >= 0 &&
                region.x + region.width <= canvasWidth &&
                region.y + region.height <= canvasHeight,
        ) { "Preview region must fit inside the full canvas capture bounds (${canvasWidth}x$canvasHeight)." }
    }
}

internal fun InMemoryCanvasService.captureCanvasPreview(
    expectedRevision: Long?,
    region: CanvasPreviewRegion?,
): CanvasPreviewSnapshot =
    CanvasPreviewCapture.capture(
        snapshot = snapshot(),
        expectedRevision = expectedRevision,
        region = region,
        imageBytes = ::readCaptureImage,
    )
