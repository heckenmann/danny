/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas.svg

import de.heckenmann.danny.canvas.CanvasPoint

/** Enforces one point limit across every subpath generated from an SVG path. */
internal class SvgPathPointBudget {
    private var count = 0

    fun add(
        points: MutableList<CanvasPoint>,
        point: CanvasPoint,
    ) {
        if (points.lastOrNull() == point) return
        require(count < MAX_POINTS) { "SVG path exceeds the point limit." }
        points.add(point)
        count++
    }

    private companion object {
        const val MAX_POINTS = 2_000
    }
}
