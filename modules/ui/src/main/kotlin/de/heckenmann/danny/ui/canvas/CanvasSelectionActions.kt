/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.CanvasSelectionAction
import de.heckenmann.danny.protocol.CanvasSelectionOperation
import de.heckenmann.danny.protocol.CanvasSnapshot

@Composable
internal fun CanvasSelectionActions(
    snapshot: CanvasSnapshot?,
    editable: Boolean,
    onOperation: (CanvasSelectionOperation) -> Unit,
) {
    val selected = snapshot?.selectedFigureIndices.orEmpty().mapNotNull { snapshot?.figures?.getOrNull(it) }
    val ordinary = selected.isNotEmpty() && selected.none { it.mindMapId != null }
    val selectedUnitCount = selected.map { it.groupId?.let { groupId -> "group:$groupId" } ?: "figure:${it.id}" }.distinct().size
    val multipleUnits = selectedUnitCount >= 2 && ordinary
    val canGroup = multipleUnits
    val canMatchSize = selected.size >= 2 && selected.none { it.groupId != null } && ordinary
    val canUngroup = selected.any { it.groupId != null } && ordinary
    var spacingAxis by remember { mutableStateOf<Boolean?>(null) }
    var spacingText by remember { mutableStateOf("16") }
    val emit: (CanvasSelectionAction, Double?) -> Unit = { action, spacing ->
        onOperation(CanvasSelectionOperation(action = action, spacing = spacing))
    }
    CanvasMenu(Icons.Filled.Tune, "Align and distribute selected figures", enabled = editable && ordinary) { close ->
        CanvasMenuItem(Icons.Filled.Tune, "Align left", close, { emit(CanvasSelectionAction.ALIGN_LEFT, null) }, multipleUnits)
        CanvasMenuItem(Icons.Filled.Tune, "Align horizontal centers", close, {
            emit(CanvasSelectionAction.ALIGN_HORIZONTAL_CENTER, null)
        }, multipleUnits)
        CanvasMenuItem(Icons.Filled.Tune, "Align right", close, { emit(CanvasSelectionAction.ALIGN_RIGHT, null) }, multipleUnits)
        CanvasMenuItem(Icons.Filled.Tune, "Align top", close, { emit(CanvasSelectionAction.ALIGN_TOP, null) }, multipleUnits)
        CanvasMenuItem(
            Icons.Filled.Tune,
            "Align vertical centers",
            close,
            { emit(CanvasSelectionAction.ALIGN_VERTICAL_CENTER, null) },
            multipleUnits,
        )
        CanvasMenuItem(Icons.Filled.Tune, "Align bottom", close, { emit(CanvasSelectionAction.ALIGN_BOTTOM, null) }, multipleUnits)
        CanvasMenuItem(
            Icons.Filled.Tune,
            "Distribute horizontally",
            close,
            { emit(CanvasSelectionAction.DISTRIBUTE_HORIZONTAL, null) },
            multipleUnits,
        )
        CanvasMenuItem(Icons.Filled.Tune, "Set horizontal gap…", close, { spacingAxis = true }, multipleUnits)
        CanvasMenuItem(
            Icons.Filled.Tune,
            "Distribute vertically",
            close,
            { emit(CanvasSelectionAction.DISTRIBUTE_VERTICAL, null) },
            multipleUnits,
        )
        CanvasMenuItem(Icons.Filled.Tune, "Set vertical gap…", close, { spacingAxis = false }, multipleUnits)
        CanvasMenuItem(
            Icons.Filled.Tune,
            "Match width to first selected",
            close,
            { emit(CanvasSelectionAction.MATCH_WIDTH, null) },
            canMatchSize,
        )
        CanvasMenuItem(
            Icons.Filled.Tune,
            "Match height to first selected",
            close,
            { emit(CanvasSelectionAction.MATCH_HEIGHT, null) },
            canMatchSize,
        )
        HorizontalDivider()
        CanvasMenuItem(Icons.Filled.Tune, "Group", close, { emit(CanvasSelectionAction.GROUP, null) }, canGroup)
        CanvasMenuItem(Icons.Filled.Tune, "Ungroup", close, { emit(CanvasSelectionAction.UNGROUP, null) }, canUngroup)
        CanvasMenuItem(Icons.Filled.Tune, "Duplicate", close, { emit(CanvasSelectionAction.DUPLICATE, null) }, editable && ordinary)
    }
    spacingAxis?.let { horizontal ->
        AlertDialog(
            onDismissRequest = { spacingAxis = null },
            title = { Text(if (horizontal) "Set horizontal gap" else "Set vertical gap") },
            text = {
                OutlinedTextField(
                    value = spacingText,
                    onValueChange = { value -> if (value.isEmpty() || value.matches(Regex("\\d{0,6}(\\.\\d{0,2})?"))) spacingText = value },
                    label = { Text("Gap in canvas units") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = spacingText.toDoubleOrNull()?.isFinite() == true,
                    onClick = {
                        emit(
                            if (horizontal) CanvasSelectionAction.DISTRIBUTE_HORIZONTAL else CanvasSelectionAction.DISTRIBUTE_VERTICAL,
                            spacingText.toDouble(),
                        )
                        spacingAxis = null
                    },
                ) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { spacingAxis = null }) { Text("Cancel") } },
        )
    }
}
