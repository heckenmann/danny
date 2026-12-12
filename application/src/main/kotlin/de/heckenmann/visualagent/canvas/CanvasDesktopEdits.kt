package de.heckenmann.visualagent.canvas

import de.heckenmann.visualagent.error.CanvasOperationException
import de.heckenmann.visualagent.protocol.CanvasEdit
import de.heckenmann.visualagent.protocol.CanvasFigureTransform
import de.heckenmann.visualagent.protocol.CanvasStackingAction

internal fun CanvasSnapshot.applyDesktopEdit(edit: CanvasEdit): CanvasSnapshot {
    val transforms = edit.transforms.associateBy(CanvasFigureTransform::index)
    val styles = edit.styleChanges.associateBy { it.figureId }
    if (edit.selection.any { it !in figures.indices } ||
        transforms.size != edit.transforms.size ||
        transforms.keys.any { it !in figures.indices } ||
        styles.size != edit.styleChanges.size ||
        styles.keys.any { id -> figures.none { it.id == id } }
    ) {
        throw CanvasOperationException("Invalid canvas edit", "Select existing figures and try again.")
    }
    if (edit.deleteSelection && (edit.styleChanges.isNotEmpty() || edit.stackingAction != null)) {
        throw CanvasOperationException("Invalid canvas edit", "Delete, style and stacking changes must be separate edits.")
    }
    val selectedIds = edit.selection.mapTo(linkedSetOf()) { index -> figures[index].id }
    val edited =
        if (edit.deleteSelection) {
            figures.filterNot { it.index in edit.selection }.mapIndexed { index, figure -> figure.copy(index = index) }
        } else {
            figures.map { figure -> transforms[figure.index]?.let(figure::transformed) ?: figure }
        }
    val styled = edited.map { figure -> styles[figure.id]?.let(figure::styled) ?: figure }
    val reordered = edit.stackingAction?.let { styled.reorder(edit.selection.toSet(), it) } ?: styled
    val selectedIndices = reordered.mapIndexedNotNullTo(linkedSetOf()) { index, figure -> index.takeIf { figure.id in selectedIds } }
    return copy(
        figureCount = reordered.size,
        figures = reordered.mapIndexed { index, figure -> figure.copy(index = index) },
        selectedFigureIndices = if (edit.deleteSelection) emptySet() else selectedIndices,
    )
}

private fun CanvasFigureSnapshot.styled(edit: de.heckenmann.visualagent.protocol.CanvasFigureStyleEdit): CanvasFigureSnapshot {
    val color = edit.color
    val strokeColor = edit.strokeColor
    if (type == "image" && color != null) {
        throw CanvasOperationException("Unsupported style", "Images do not support color changes.")
    }
    if (color != null && parseHexColor(color) == null) {
        throw CanvasOperationException("Invalid color", "Canvas colors must use #RRGGBB or #AARRGGBB hex.")
    }
    if (edit.updateStrokeColor && type !in SHAPE_TYPES) {
        throw CanvasOperationException("Unsupported style", "Only shapes support a separate outline color.")
    }
    if (strokeColor != null && parseHexColor(strokeColor) == null) {
        throw CanvasOperationException("Invalid color", "Canvas colors must use #RRGGBB or #AARRGGBB hex.")
    }
    return copy(
        color = color ?: this.color,
        strokeColor = if (edit.updateStrokeColor) strokeColor else this.strokeColor,
    )
}

private val SHAPE_TYPES = setOf("rectangle", "circle")

private fun List<CanvasFigureSnapshot>.reorder(
    selectedIndices: Set<Int>,
    action: CanvasStackingAction,
): List<CanvasFigureSnapshot> {
    val blocks = mutableListOf<MutableList<CanvasFigureSnapshot>>()
    val blockByKey = mutableMapOf<String, MutableList<CanvasFigureSnapshot>>()
    for (figure in this) {
        val key = figure.mindMapId?.let { "mind-map:$it" } ?: "figure:${figure.id}"
        val block = blockByKey.getOrPut(key) { mutableListOf<CanvasFigureSnapshot>().also(blocks::add) }
        block += figure
    }
    val selectedIds = selectedIndices.mapNotNullTo(hashSetOf()) { index -> getOrNull(index)?.id }
    val selectedBlocks = blocks.filter { block -> block.any { it.id in selectedIds } }.toSet()
    if (selectedBlocks.isEmpty()) return this
    val reordered = blocks.toMutableList()
    when (action) {
        CanvasStackingAction.BRING_TO_FRONT -> {
            val moving = reordered.filter { it in selectedBlocks }
            reordered.removeAll(selectedBlocks)
            reordered.addAll(moving)
        }
        CanvasStackingAction.SEND_TO_BACK -> {
            val moving = reordered.filter { it in selectedBlocks }
            reordered.removeAll(selectedBlocks)
            reordered.addAll(0, moving)
        }
        CanvasStackingAction.BRING_FORWARD ->
            for (index in reordered.lastIndex - 1 downTo 0) {
                if (reordered[index] in selectedBlocks && reordered[index + 1] !in selectedBlocks) {
                    val selected = reordered.removeAt(index)
                    reordered.add(index + 1, selected)
                }
            }
        CanvasStackingAction.SEND_BACKWARD ->
            for (index in 1 until reordered.size) {
                if (reordered[index] in selectedBlocks && reordered[index - 1] !in selectedBlocks) {
                    val previous = reordered.removeAt(index - 1)
                    reordered.add(index, previous)
                }
            }
    }
    return reordered.flatten()
}

private fun CanvasFigureSnapshot.transformed(transform: CanvasFigureTransform): CanvasFigureSnapshot {
    val points = transform.points.map { CanvasPoint(it.x, it.y) }
    val bend = transform.bend?.let { CanvasPoint(it.x, it.y) }
    val expectedPoints =
        when (type) {
            "line" -> 2..2
            "stroke" -> 2..InMemoryCanvasService.MAX_STROKE_POINTS
            else -> 0..0
        }
    val coordinates = listOf(transform.x, transform.y, transform.width, transform.height, transform.rotation)
    if (coordinates.any { !it.toFloat().isFinite() } ||
        transform.width < 0 ||
        transform.height < 0 ||
        points.size !in expectedPoints ||
        points.any { !it.x.toFloat().isFinite() || !it.y.toFloat().isFinite() } ||
        (bend != null && (type != "line" || !bend.x.toFloat().isFinite() || !bend.y.toFloat().isFinite()))
    ) {
        throw CanvasOperationException("Invalid canvas geometry", "Adjust the figure and try again.")
    }
    return copy(
        x = transform.x,
        y = transform.y,
        width = transform.width,
        height = transform.height,
        points = points,
        rotation = transform.rotation,
        bend = bend,
    )
}

internal fun CanvasFigureSnapshot.resized(
    newWidth: Double,
    newHeight: Double,
): CanvasFigureSnapshot {
    val horizontal = if (width > 0) newWidth / width else 1.0
    val vertical = if (height > 0) newHeight / height else 1.0
    return copy(
        width = newWidth,
        height = newHeight,
        points = points.map { CanvasPoint(it.x * horizontal, it.y * vertical) },
        bend = bend?.let { CanvasPoint(it.x * horizontal, it.y * vertical) },
    )
}
