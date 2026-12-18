/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import codes.side.colorpicker.material3.ColorPickerDialog
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.CanvasStackingAction
import de.heckenmann.danny.ui.components.ActionIconButton

private val canvasColorPresets = listOf("#1D4ED8", "#16A34A", "#DC2626", "#F59E0B", "#7C3AED", "#0F172A", "#FFFFFF")

@Composable
internal fun CanvasStyleActions(
    snapshot: CanvasSnapshot?,
    editable: Boolean,
    onColor: (List<String>, String) -> Unit,
    onOutline: (List<String>, String?) -> Unit,
    onStack: (CanvasStackingAction) -> Unit,
) {
    val fallbackColor = MaterialTheme.colorScheme.primary
    val selected = snapshot?.figures.orEmpty().filter { it.index in snapshot?.selectedFigureIndices.orEmpty() }
    val colorTargets = selected.filter { it.type != "image" && it.mindMapRole != "connector" }
    val outlineTargets = selected.filter { it.type in setOf("rectangle", "circle") && it.mindMapRole != "connector" }
    var pickerForOutline by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var pickerInitial by remember { mutableStateOf(fallbackColor) }

    CanvasActionMenu(Icons.Filled.Palette, "Canvas colors", editable && colorTargets.isNotEmpty()) { close ->
        val selectedColors = colorTargets.map(CanvasFigureSnapshot::color).distinct()
        if (selectedColors.size > 1) {
            CanvasMixedColorSwatch(selectedColors)
            Text("Mixed selected colors")
        }
        DropdownMenuItem(
            text = { Text("Fill, text or stroke color") },
            onClick = {
                pickerForOutline = false
                pickerInitial = selectedColor(colorTargets, fallbackColor)
                showPicker = true
                close()
            },
            enabled = colorTargets.isNotEmpty(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            canvasColorPresets.forEach { color ->
                CanvasColorSwatch(color) {
                    onColor(colorTargets.map(CanvasFigureSnapshot::id), color)
                    close()
                }
            }
        }
        DropdownMenuItem(text = { Text("No fill") }, onClick = {
            onColor(colorTargets.filter(::supportsFill).map(CanvasFigureSnapshot::id), "#00000000")
            close()
        }, enabled = colorTargets.any(::supportsFill))
        DropdownMenuItem(
            text = { Text("Shape outline") },
            onClick = {
                pickerForOutline = true
                pickerInitial = selectedColor(outlineTargets, fallbackColor, outline = true)
                showPicker = true
                close()
            },
            enabled = outlineTargets.isNotEmpty(),
        )
        if (outlineTargets.isNotEmpty()) {
            DropdownMenuItem(text = { Text("Remove outline") }, onClick = {
                onOutline(outlineTargets.map(CanvasFigureSnapshot::id), null)
                close()
            })
        }
        DropdownMenuItem(text = { Text("Custom color…") }, onClick = {
            pickerForOutline = false
            pickerInitial = selectedColor(colorTargets, fallbackColor)
            showPicker =
                true
            close()
        })
    }

    CanvasActionMenu(Icons.Filled.Layers, "Arrange selected figures", editable && selected.isNotEmpty()) { close ->
        val layer = selected.singleOrNull()?.let { "Layer ${it.index + 1} of ${snapshot?.figureCount ?: 0}" }
        if (layer != null) Text(layer, modifier = Modifier.semantics { contentDescription = layer })
        listOf(
            CanvasStackingAction.BRING_TO_FRONT to "Bring to Front",
            CanvasStackingAction.BRING_FORWARD to "Bring Forward",
            CanvasStackingAction.SEND_BACKWARD to "Send Backward",
            CanvasStackingAction.SEND_TO_BACK to "Send to Back",
        ).forEach { (action, label) ->
            DropdownMenuItem(
                text = { Text(label) },
                onClick = {
                    onStack(action)
                    close()
                },
                enabled = snapshot?.canStack(action) == true,
            )
        }
    }

    if (showPicker) {
        ColorPickerDialog(
            initialColor = pickerInitial,
            onColorSelected = { color ->
                val value =
                    color
                        .toArgb()
                        .toUInt()
                        .toString(16)
                        .padStart(8, '0')
                        .uppercase()
                        .let { "#$it" }
                if (pickerForOutline) {
                    onOutline(outlineTargets.map(CanvasFigureSnapshot::id), value)
                } else {
                    onColor(colorTargets.map(CanvasFigureSnapshot::id), value)
                }
                showPicker = false
            },
            onDismissRequest = { showPicker = false },
        )
    }
}

@Composable
private fun CanvasActionMenu(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ActionIconButton(icon, label, onClick = { expanded = true }, enabled = enabled, selected = expanded)
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) { content { expanded = false } }
}

@Composable
private fun CanvasColorSwatch(
    color: String,
    onClick: () -> Unit,
) {
    val parsed = color.toComposeColor(MaterialTheme.colorScheme.primary)
    Box(
        modifier =
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(parsed)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clickable(onClick = onClick, role = Role.Button)
                .semantics { contentDescription = "Use color $color" },
    )
}

@Composable
private fun CanvasMixedColorSwatch(colors: List<String>) {
    val swatches = colors.take(2).map { it.toComposeColor(MaterialTheme.colorScheme.primary) }
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .drawBehind {
                swatches.forEachIndexed { index, color ->
                    drawRect(
                        color,
                        topLeft =
                            androidx.compose.ui.geometry
                                .Offset(size.width * index / swatches.size, 0f),
                        size = size.copy(width = size.width / swatches.size),
                    )
                }
            }.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .semantics {
                contentDescription = if (colors.size > 1) "Mixed selected colors" else "Selected color ${colors.firstOrNull()}"
            },
    )
}

private fun selectedColor(
    figures: List<CanvasFigureSnapshot>,
    fallback: Color,
    outline: Boolean = false,
): Color =
    (if (outline) figures.firstOrNull()?.strokeColor else figures.firstOrNull()?.color)
        ?.toComposeColor(fallback) ?: fallback

private fun supportsFill(figure: CanvasFigureSnapshot): Boolean = figure.type in setOf("rectangle", "circle")

private fun CanvasSnapshot.canStack(action: CanvasStackingAction): Boolean {
    val selected =
        figures
            .filter { it.index in selectedFigureIndices }
            .mapNotNull {
                it.mindMapId?.let { id -> "map:$id" }
                    ?: "figure:${it.id}"
            }.toSet()
    val blocks = figures.mapNotNull { it.mindMapId?.let { id -> "map:$id" } ?: "figure:${it.id}" }.distinct()
    if (selected.isEmpty()) return false
    val first = blocks.indexOfFirst { it in selected }
    val last = blocks.indexOfLast { it in selected }
    return when (action) {
        CanvasStackingAction.BRING_TO_FRONT -> last < blocks.lastIndex
        CanvasStackingAction.BRING_FORWARD -> last < blocks.lastIndex && blocks.drop(last + 1).any { it !in selected }
        CanvasStackingAction.SEND_BACKWARD -> first > 0 && blocks.take(first).any { it !in selected }
        CanvasStackingAction.SEND_TO_BACK -> first > 0
    }
}
