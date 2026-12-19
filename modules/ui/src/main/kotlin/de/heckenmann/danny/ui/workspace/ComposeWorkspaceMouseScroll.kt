/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val HORIZONTAL_WHEEL_SCROLL_STEP = 50f

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.workspaceMouseScroll(
    scrollState: LazyListState,
    canScroll: Boolean,
    scrollScope: CoroutineScope,
): Modifier =
    onPointerEvent(PointerEventType.Scroll) { event ->
        if (event.changes.any { it.isConsumed }) return@onPointerEvent
        val change = event.changes.firstOrNull()
        val horizontalScrollDelta =
            workspaceHorizontalScrollDelta(
                change?.scrollDelta ?: Offset.Zero,
                event.keyboardModifiers.isShiftPressed,
            )
        if (horizontalScrollDelta != 0f && canScroll) {
            scrollScope.launch {
                scrollState.scrollBy(horizontalScrollDelta * HORIZONTAL_WHEEL_SCROLL_STEP)
            }
            event.changes.forEach { it.consume() }
        }
    }.onPointerEvent(PointerEventType.Press) { event ->
        if (event.changes.any { it.isConsumed }) return@onPointerEvent
        val horizontalButtonDelta =
            workspaceHorizontalButtonScrollDelta(
                event.buttons.isBackPressed,
                event.buttons.isForwardPressed,
            )
        if (horizontalButtonDelta != 0f && canScroll) {
            scrollScope.launch {
                scrollState.scrollBy(horizontalButtonDelta * HORIZONTAL_WHEEL_SCROLL_STEP)
            }
            event.changes.forEach { it.consume() }
        }
    }

internal fun workspaceHorizontalScrollDelta(
    scrollDelta: Offset,
    shiftPressed: Boolean,
): Float =
    when {
        scrollDelta.x != 0f -> scrollDelta.x
        shiftPressed -> scrollDelta.y
        else -> 0f
    }

internal fun workspaceHorizontalButtonScrollDelta(
    backPressed: Boolean,
    forwardPressed: Boolean,
): Float =
    when {
        backPressed && !forwardPressed -> -1f
        forwardPressed && !backPressed -> 1f
        else -> 0f
    }
