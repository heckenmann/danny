package de.heckenmann.visualagent.canvas

internal fun CanvasSnapshot.historyCopy() =
    copy(selectedFigureIndices = emptySet(), canUndo = false, canRedo = false, viewRequests = emptyList())
