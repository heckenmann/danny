package de.heckenmann.danny.canvas

internal fun CanvasSnapshot.historyCopy() =
    copy(selectedFigureIndices = emptySet(), canUndo = false, canRedo = false, viewRequests = emptyList())
