/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CanvasLayoutValidatorTest {
    @Test
    fun `reports accidental overlaps but ignores contained labels and known mind map relationships`() {
        val snapshot =
            snapshot(
                rectangle(0, 0.0, 0.0, 100.0, 70.0, id = "container"),
                text(1, 10.0, 10.0, 40.0, 24.0, "Label", id = "contained-label"),
                rectangle(2, 80.0, 0.0, 60.0, 60.0, id = "overlap-a"),
                rectangle(3, 120.0, 10.0, 60.0, 60.0, id = "overlap-b"),
                rectangle(4, 200.0, 0.0, 60.0, 60.0, id = "mind-map-card", mindMapId = "map-1", nodeId = "node-1", role = "node-card"),
                text(
                    5,
                    210.0,
                    10.0,
                    40.0,
                    24.0,
                    "Node",
                    id = "mind-map-label",
                    mindMapId = "map-1",
                    nodeId = "node-1",
                    role = "node-label",
                ),
                rectangle(6, 220.0, 0.0, 60.0, 60.0, id = "other-node-card", mindMapId = "map-1", nodeId = "node-2", role = "node-card"),
            )

        val report = CanvasLayoutValidator.validate(snapshot, CanvasLayoutValidationRequest(minimumSpacing = 0.0))

        assertTrue(report.findings.any { it.rule == "overlap" && it.figureIds == listOf("overlap-a", "overlap-b") })
        assertFalse(report.findings.any { it.rule == "overlap" && "contained-label" in it.figureIds })
        assertFalse(report.findings.any { it.rule == "overlap" && it.figureIds == listOf("mind-map-card", "mind-map-label") })
        assertTrue(report.findings.any { it.rule == "overlap" && it.figureIds == listOf("mind-map-label", "other-node-card") })
        assertTrue(report.complete)
    }

    @Test
    fun `reports measured multiline text overflow and clipping after rotation`() {
        val figure =
            text(0, 20.0, 20.0, 32.0, 20.0, "A long multiline label\nwith a second line\nand a third", id = "long-label", rotation = 45.0)
        val region = CanvasLayoutBounds(28.0, 18.0, 12.0, 12.0)

        val report =
            CanvasLayoutValidator.validate(
                snapshot(figure),
                CanvasLayoutValidationRequest(scope = CanvasLayoutScope(region = region)),
            )

        assertTrue(report.findings.any { it.rule == "textOverflow" && it.figureIds == listOf("long-label") })
        assertTrue(report.findings.any { it.rule == "clipping" && it.figureIds == listOf("long-label") })
        assertTrue(report.findings.all { it.region.width > 0.0 && it.region.height > 0.0 })
    }

    @Test
    fun `includes rectangle stroke when reporting clipping`() {
        val figure = rectangle(0, 10.0, 10.0, 20.0, 20.0, id = "outlined").copy(strokeColor = "#000000", strokeWidth = 8.0)
        val region = CanvasLayoutBounds(10.0, 10.0, 20.0, 20.0)

        val report =
            CanvasLayoutValidator.validate(
                snapshot(figure),
                CanvasLayoutValidationRequest(scope = CanvasLayoutScope(region = region)),
            )

        assertTrue(report.findings.any { it.rule == "clipping" && it.figureIds == listOf("outlined") })
    }

    @Test
    fun `reports low contrast for solid backgrounds and unknown for transparent ones`() {
        val solid =
            snapshot(
                rectangle(0, 0.0, 0.0, 120.0, 50.0, "#FFFFFFFF", "solid"),
                text(1, 8.0, 8.0, 100.0, 28.0, "Low contrast", "#FFFFFFFF", "solid-text"),
            )
        val transparent =
            snapshot(
                rectangle(0, 0.0, 0.0, 120.0, 50.0, "#00000000", "transparent"),
                text(1, 8.0, 8.0, 100.0, 28.0, "Unknown", "#FFFFFFFF", "transparent-text"),
            )

        val solidReport = CanvasLayoutValidator.validate(solid, CanvasLayoutValidationRequest(minimumSpacing = 0.0))
        val transparentReport = CanvasLayoutValidator.validate(transparent, CanvasLayoutValidationRequest(minimumSpacing = 0.0))

        assertTrue(solidReport.findings.any { it.rule == "lowContrast" && it.measuredValue == 1.0 })
        assertTrue(transparentReport.findings.any { it.rule == "contrastUnknown" && it.severity == "unknown" })
        assertFalse(transparentReport.findings.any { it.rule == "lowContrast" })
    }

    @Test
    fun `resolved issues disappear on revalidation without changing unrelated figures`() {
        val before =
            snapshot(
                rectangle(0, 0.0, 0.0, 50.0, 50.0, id = "moving"),
                rectangle(1, 30.0, 0.0, 50.0, 50.0, id = "neighbor"),
                rectangle(2, 200.0, 0.0, 50.0, 50.0, id = "unrelated"),
            )
        val after =
            before.copy(
                figures =
                    before.figures.map {
                        if (it.id ==
                            "moving"
                        ) {
                            it.copy(x = 0.0, y = 100.0)
                        } else {
                            it
                        }
                    },
                revision = before.revision + 1,
            )

        val firstReport = CanvasLayoutValidator.validate(before, CanvasLayoutValidationRequest(minimumSpacing = 0.0))
        val secondReport = CanvasLayoutValidator.validate(after, CanvasLayoutValidationRequest(minimumSpacing = 0.0))

        assertTrue(firstReport.findings.any { it.rule == "overlap" })
        assertFalse(secondReport.findings.any { it.rule == "overlap" })
        assertNotEquals(before, after)
        assertTrue(after.figures.any { it.id == "unrelated" && it.x == 200.0 })
    }

    @Test
    fun `large scenes stop at the work budget and report the incomplete scan`() {
        val figures = (0..1_002).map { index -> rectangle(index, index * 40.0, 0.0, 10.0, 10.0, id = "figure-$index") }

        val report = CanvasLayoutValidator.validate(snapshot(*figures.toTypedArray()), CanvasLayoutValidationRequest(minimumSpacing = 0.0))

        assertEquals(1_000, report.scannedFigureCount)
        assertEquals(1_003, report.totalFigureCount)
        assertFalse(report.complete)
        assertTrue("figureScanBudgetExceeded" in report.skippedChecks)
    }

    private fun snapshot(vararg figures: CanvasFigureSnapshot) =
        CanvasSnapshot(
            figureCount = figures.size,
            zoomPercent = 100,
            gridVisible = false,
            figures = figures.toList(),
            revision = 7,
            documentId = "document-1",
        )

    private fun rectangle(
        index: Int,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        color: String = "#FFFFFFFF",
        id: String,
        mindMapId: String? = null,
        nodeId: String? = null,
        role: String? = null,
    ) = CanvasFigureSnapshot(
        index = index,
        type = "rectangle",
        x = x,
        y = y,
        width = width,
        height = height,
        color = color,
        id = id,
        mindMapId = mindMapId,
        mindMapNodeId = nodeId,
        mindMapRole = role,
    )

    private fun text(
        index: Int,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        content: String,
        color: String = "#FF000000",
        id: String,
        rotation: Double = 0.0,
        mindMapId: String? = null,
        nodeId: String? = null,
        role: String? = null,
    ) = CanvasFigureSnapshot(
        index = index,
        type = "text",
        x = x,
        y = y,
        width = width,
        height = height,
        content = content,
        color = color,
        id = id,
        rotation = rotation,
        mindMapId = mindMapId,
        mindMapNodeId = nodeId,
        mindMapRole = role,
    )
}
