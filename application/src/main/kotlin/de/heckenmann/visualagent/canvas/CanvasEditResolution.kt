package de.heckenmann.visualagent.canvas

import de.heckenmann.visualagent.error.CanvasOperationException
import de.heckenmann.visualagent.protocol.CanvasEdit
import de.heckenmann.visualagent.protocol.CanvasFigureTransform

internal fun InMemoryCanvasService.resolveCanvasEdit(edit: CanvasEdit): CanvasEdit {
    if (edit.documentId != documentId) {
        throw CanvasOperationException("Canvas document changed", "Refresh the canvas before applying this edit.", retryable = true)
    }
    val selectedById = edit.selectionIds.mapTo(linkedSetOf()) { id -> requireFigureId(id).index }
    if (edit.selectionIds.isNotEmpty() && edit.selection.isNotEmpty()) {
        val indexedSelectionIds = edit.selection.mapTo(linkedSetOf()) { index -> requireFigure(index).id }
        if (indexedSelectionIds != edit.selectionIds) {
            throw CanvasOperationException("Canvas changed", "Refresh the canvas before applying this edit.", retryable = true)
        }
    }
    val transformIds = edit.transforms.mapNotNull(CanvasFigureTransform::figureId)
    if (transformIds.distinct().size != transformIds.size) {
        throw CanvasOperationException("Invalid canvas edit", "Each figure may be transformed only once per edit.")
    }
    val transforms = edit.transforms.map(::resolveCanvasTransform)
    val selection = if (edit.selectionIds.isEmpty()) edit.selection else selectedById
    return edit.copy(selection = selection, transforms = transforms)
}

private fun InMemoryCanvasService.resolveCanvasTransform(transform: CanvasFigureTransform): CanvasFigureTransform {
    val figure = transform.figureId?.let(::requireFigureId) ?: return transform
    if (transform.index >= 0 && transform.index != figure.index) {
        throw CanvasOperationException("Canvas changed", "Refresh the canvas before applying this edit.", retryable = true)
    }
    return transform.copy(index = figure.index)
}
