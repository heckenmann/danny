/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.components.ManipulationCursor
import de.heckenmann.danny.ui.components.manipulationCursor
import kotlin.math.roundToInt

@Composable
internal fun CanvasLayerWidthResizer(
    width: Float,
    minWidth: Float,
    maxWidth: Float,
    onWidthChange: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val currentWidth = rememberUpdatedState(width)
    val widthChanged = rememberUpdatedState(onWidthChange)
    Box(
        Modifier
            .fillMaxHeight()
            .width(12.dp)
            .manipulationCursor(ManipulationCursor.RESIZE_HORIZONTAL)
            .pointerInput(minWidth, maxWidth) {
                var dragWidth = currentWidth.value
                detectDragGestures(
                    onDragStart = { dragWidth = currentWidth.value },
                ) { change, dragAmount ->
                    change.consume()
                    dragWidth = (dragWidth + with(density) { dragAmount.x.toDp().value }).coerceIn(minWidth, maxWidth)
                    widthChanged.value(dragWidth)
                }
            }.onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val nextWidth =
                        when (event.key) {
                            Key.DirectionLeft -> currentWidth.value - RESIZE_KEY_STEP
                            Key.DirectionRight -> currentWidth.value + RESIZE_KEY_STEP
                            else -> return@onKeyEvent false
                        }.coerceIn(minWidth, maxWidth)
                    if (nextWidth != currentWidth.value) widthChanged.value(nextWidth)
                    true
                }
            }.semantics {
                contentDescription = "Resize layer panel width"
                stateDescription = "${width.roundToInt()} dp"
            }.testTag("Canvas layer width resizer")
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant)
                .padding(horizontal = 3.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(2) {
                Box(
                    Modifier
                        .size(width = 1.dp, height = 22.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
        }
    }
}

private const val RESIZE_KEY_STEP = 24f
