/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.canvas

import de.heckenmann.danny.error.CanvasOperationException
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureTransform
import de.heckenmann.danny.protocol.CanvasPoint as ProtocolCanvasPoint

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
    val nameIds = edit.nameChanges.map { it.figureId }
    if (nameIds.distinct().size != nameIds.size) {
        throw CanvasOperationException("Invalid canvas edit", "Each figure may be renamed only once per edit.")
    }
    nameIds.forEach { id ->
        val figure = requireFigureId(id)
        if (figure.mindMapId != null) {
            throw CanvasOperationException("Unsupported layer name", "Rename mind-map nodes through their node text.")
        }
    }
    if (edit.nameChanges.any { (it.displayName?.length ?: 0) > 120 }) {
        throw CanvasOperationException("Invalid layer name", "Layer names must be 120 characters or fewer.")
    }
    val textIds = edit.textChanges.map { it.figureId }
    if (textIds.distinct().size != textIds.size) {
        throw CanvasOperationException("Invalid text edit", "Each figure may be edited only once per edit.")
    }
    edit.textChanges.forEach { change ->
        val figure = requireFigureId(change.figureId)
        if (figure.type != "text" && figure.mindMapRole !in setOf("node-card", "node-label")) {
            throw CanvasOperationException("Unsupported text edit", "Only text figures and mind-map labels can be edited.")
        }
        if (change.text.length > 32_768) {
            throw CanvasOperationException("Text is too long", "Canvas text must be 32,768 characters or fewer.")
        }
    }
    edit.layerMove?.beforeFigureId?.let(::requireFigureId)
    val selection = if (edit.selectionIds.isEmpty()) edit.selection else selectedById
    val expandedSelection = expandGroupedSelection(selection)
    val expandedTransforms = expandGroupedTransforms(transforms)
    if (edit.selectionOperation != null &&
        (
            edit.deleteSelection ||
                transforms.isNotEmpty() ||
                edit.styleChanges.isNotEmpty() ||
                edit.nameChanges.isNotEmpty() ||
                edit.textChanges.isNotEmpty() ||
                edit.stackingAction != null ||
                edit.layerMove != null
        )
    ) {
        throw CanvasOperationException("Invalid selection operation", "Selection operations must be submitted as a separate edit.")
    }
    return edit.copy(selection = expandedSelection, transforms = expandedTransforms)
}

internal fun InMemoryCanvasService.expandGroupedSelection(selection: Set<Int>): Set<Int> {
    val groupIds = selection.mapNotNullTo(hashSetOf()) { index -> figures.getOrNull(index)?.groupId }
    if (groupIds.isEmpty()) return selection
    return selection + figures.mapNotNull { figure -> figure.index.takeIf { figure.groupId in groupIds } }
}

private fun InMemoryCanvasService.expandGroupedTransforms(transforms: List<CanvasFigureTransform>): List<CanvasFigureTransform> {
    val supplied = transforms.associateBy(CanvasFigureTransform::index)
    if (supplied.size != transforms.size) {
        throw CanvasOperationException("Invalid canvas edit", "Each figure may be transformed only once per edit.")
    }
    val result = transforms.toMutableList()
    val groups =
        transforms
            .mapNotNull { transform ->
                figures.getOrNull(transform.index)?.groupId?.let { it to transform }
            }.groupBy({ it.first }, { it.second })
    groups.forEach { (groupId, groupTransforms) ->
        val members = figures.filter { it.groupId == groupId }
        val deltas =
            groupTransforms.map { transform ->
                val source = requireFigure(transform.index)
                (transform.x - source.x) to (transform.y - source.y)
            }
        val delta = deltas.first()
        val isTranslation = deltas.all { (x, y) -> kotlin.math.abs(x - delta.first) < 1e-8 && kotlin.math.abs(y - delta.second) < 1e-8 }
        if (isTranslation) {
            val suppliedIds = groupTransforms.mapNotNullTo(hashSetOf()) { transform -> figures.getOrNull(transform.index)?.id }
            members.filterNot { it.id in suppliedIds }.forEach { member ->
                result +=
                    CanvasFigureTransform(
                        index = member.index,
                        x = member.x + delta.first,
                        y = member.y + delta.second,
                        width = member.width,
                        height = member.height,
                        points = member.points.map { ProtocolCanvasPoint(it.x, it.y) },
                        rotation = member.rotation,
                        bend = member.bend?.let { ProtocolCanvasPoint(it.x, it.y) },
                        figureId = member.id,
                        startBinding = member.startBinding,
                        endBinding = member.endBinding,
                        strokeStyle = member.strokeStyle,
                    )
            }
        }
    }
    return result
}

private fun InMemoryCanvasService.resolveCanvasTransform(transform: CanvasFigureTransform): CanvasFigureTransform {
    val figure = transform.figureId?.let(::requireFigureId) ?: return transform
    if (transform.index >= 0 && transform.index != figure.index) {
        throw CanvasOperationException("Canvas changed", "Refresh the canvas before applying this edit.", retryable = true)
    }
    if (transform.updateBindings) {
        if (figure.type !=
            "arrow"
        ) {
            throw CanvasOperationException("Invalid connector edit", "Only arrow connectors have attached endpoints.")
        }
        (listOfNotNull(transform.startBinding, transform.endBinding)).forEach { id ->
            val target = requireFigureId(id)
            if (target.type !in setOf("rectangle", "circle", "triangle") || target.mindMapRole == "connector") {
                throw CanvasOperationException(
                    "Invalid connector target",
                    "Connectors can attach only to rectangles, circles, and mind-map node cards.",
                )
            }
        }
    }
    if (transform.strokeStyle != null && transform.strokeStyle !in setOf("solid", "dashed", "dotted")) {
        throw CanvasOperationException("Invalid connector style", "Stroke style must be solid, dashed, or dotted.")
    }
    return transform.copy(index = figure.index)
}
