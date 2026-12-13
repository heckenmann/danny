package de.heckenmann.visualagent.canvas

internal fun InMemoryCanvasService.commitBatchSnapshot(snapshot: CanvasSnapshot): CanvasSnapshot =
    synchronized(lock) {
        recordUndoPoint()
        figures.clear()
        figures.addAll(snapshot.figures)
        selectedFigureIndices.clear()
        selectedFigureIndices.addAll(snapshot.selectedFigureIndices)
        revision++
        toSnapshot().also { lastCommittedSnapshot = it.historyCopy() }
    }
