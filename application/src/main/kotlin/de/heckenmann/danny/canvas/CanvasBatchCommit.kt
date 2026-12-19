/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

internal fun InMemoryCanvasService.commitBatchSnapshot(snapshot: CanvasSnapshot): CanvasSnapshot =
    synchronized(lock) {
        val previous = lastCommittedSnapshot
        recordUndoPoint()
        figures.clear()
        figures.addAll(snapshot.figures)
        selectedFigureIndices.clear()
        selectedFigureIndices.addAll(snapshot.selectedFigureIndices)
        revision++
        recordChange(previous, toSnapshot(), "batch")
        toSnapshot().also {
            lastCommittedSnapshot = it.historyCopy()
        }
    }
