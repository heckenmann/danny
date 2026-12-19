/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Rectangle
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun CanvasLayerRow(
    layer: CanvasLayerRow,
    selected: Boolean,
    editable: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: (() -> Unit)?,
    handleModifier: Modifier,
    dragging: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
        shape = MaterialTheme.shapes.small,
        color =
            if (dragging) {
                MaterialTheme.colorScheme.secondaryContainer
            } else if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                Color.Transparent
            },
        border = if (dragging) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            Modifier.height(54.dp).padding(start = 4.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onSelect(true) },
                enabled = editable,
                modifier =
                    Modifier
                        .size(40.dp)
                        .semantics { contentDescription = "Select ${layer.label}" }
                        .testTag("Canvas layer selection: ${layer.id}"),
            )
            Icon(
                layer.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                layer.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(enabled = editable, role = Role.Button) { onSelect(false) },
            )
            IconButton(onClick = onMoveUp, enabled = editable && canMoveUp, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move ${layer.label} toward front")
            }
            IconButton(onClick = onMoveDown, enabled = editable && canMoveDown, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move ${layer.label} toward back")
            }
            if (onRename != null) {
                IconButton(onClick = onRename, enabled = editable, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Edit, contentDescription = "Rename ${layer.label}")
                }
            }
            Icon(
                Icons.Filled.DragIndicator,
                contentDescription = "Drag ${layer.label} to reorder",
                modifier = handleModifier.size(40.dp).focusable().testTag("Canvas layer handle: ${layer.id}"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun LayerInsertionMarker() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 8.dp).height(2.dp),
        thickness = 2.dp,
        color = MaterialTheme.colorScheme.primary,
    )
}

private fun CanvasLayerRow.icon() =
    when (type) {
        "rectangle" -> Icons.Filled.Rectangle
        "circle" -> Icons.Filled.Circle
        "text" -> Icons.Filled.TextFields
        "image" -> Icons.Filled.Image
        "line" -> Icons.Filled.Timeline
        "stroke" -> Icons.Filled.Gesture
        "mind-map" -> Icons.Filled.AccountTree
        else -> Icons.Filled.Rectangle
    }
