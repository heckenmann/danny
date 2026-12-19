/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.protocol.CanvasViewRequest
import de.heckenmann.danny.protocol.CanvasViewState

internal fun InMemoryCanvasService.acceptView(view: CanvasViewState): Boolean =
    synchronized(lock) {
        if (view.generation != viewGeneration ||
            view.appliedSequence !in (appliedView?.appliedSequence ?: 0L)..viewSequence
        ) {
            return@synchronized false
        }
        require(view.scale.isFinite() && view.scale > 0f && view.offsetX.isFinite() && view.offsetY.isFinite())
        require(view.surfaceWidth in 0..MAX_VIEWPORT_DIMENSION && view.surfaceHeight in 0..MAX_VIEWPORT_DIMENSION)
        require(view.visible != true || view.surfaceWidth > 0 && view.surfaceHeight > 0)
        require(view.mode in setOf("SELECT", "PEN", "PAN", "ARROW"))
        appliedView = view
        while (viewRequests.firstOrNull()?.let { it.sequence <= view.appliedSequence } == true) viewRequests.removeFirst()
        true
    }

private const val MAX_VIEWPORT_DIMENSION = 100_000

internal fun InMemoryCanvasService.enqueueView(
    action: String,
    deltaX: Double,
    deltaY: Double,
): CanvasSnapshot =
    synchronized(lock) {
        require(deltaX in -100000.0..100000.0 && deltaY in -100000.0..100000.0) { "Invalid pan distance." }
        require(viewRequests.size < 32) { "Canvas view queue full. Open the canvas to apply pending requests." }
        viewRequests.addLast(CanvasViewRequest(++viewSequence, action, deltaX, deltaY))
        toSnapshot()
    }
