/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.ui.components.ActionIconButton

@Composable
internal fun CanvasTextActions(
    snapshot: CanvasSnapshot?,
    editable: Boolean,
    onBeginEdit: (CanvasFigureSnapshot) -> Unit,
) {
    val selected = snapshot.selectedTextFigure()
    ActionIconButton(
        icon = Icons.Filled.Edit,
        description = "Edit selected text",
        enabled = editable && selected != null,
        onClick = {
            selected?.let(onBeginEdit)
        },
    )
}

internal data class CanvasTextEditRequest(
    val figureId: String,
    val revision: Long,
    val documentId: String?,
    val content: String,
)

internal fun CanvasSnapshot?.selectedTextFigure() =
    this?.let { snapshot ->
        val selected = snapshot.selectedFigureIndices.mapNotNull(snapshot.figures::getOrNull)
        selected.singleOrNull()?.takeIf { it.type == "text" }
            ?: selected
                .takeIf { figures ->
                    figures.isNotEmpty() &&
                        figures.all {
                            it.mindMapId != null &&
                                it.mindMapNodeId != null &&
                                it.mindMapRole in
                                setOf(
                                    "node-card",
                                    "node-label",
                                )
                        } &&
                        figures.map { it.mindMapId to it.mindMapNodeId }.distinct().size == 1
                }?.firstOrNull { it.mindMapRole == "node-label" }
    }

internal fun clampedCanvasEditorY(
    y: Int,
    editorHeight: Int,
    viewportHeight: Int,
): Int = y.coerceIn(0, (viewportHeight - editorHeight).coerceAtLeast(0))
