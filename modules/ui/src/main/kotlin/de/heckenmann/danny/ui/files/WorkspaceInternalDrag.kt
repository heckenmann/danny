/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import kotlinx.coroutines.delay

/** A workspace item and its relative path as displayed when the drag starts. */
internal data class WorkspaceDragEntry(
    /** File or directory identity sent to the workspace port. */
    val source: WorkspaceMutationSource,
    /** Workspace-relative path used to validate the proposed target. */
    val path: String,
)

/** Coordinates and payload for one visible workspace drag source or destination. */
internal class WorkspaceDragRegion {
    var coordinates: LayoutCoordinates? = null
    var source: (() -> List<WorkspaceDragEntry>)? = null
    var directory: String? = null

    fun contains(point: Offset): Boolean = coordinates?.takeIf { it.isAttached }?.boundsInRoot()?.contains(point) == true
}

/** Folder target under the pointer. */
internal data class WorkspaceDragTarget(
    /** Visible region that receives the hover indicator. */
    val region: WorkspaceDragRegion,
    /** Workspace-relative folder path. */
    val directory: String,
    /** Whether the complete drag selection can move to this folder. */
    val allowed: Boolean,
)

/** Maintains the drag at panel scope so lazy rows can disappear during hover navigation. */
internal class WorkspaceInternalDrag {
    val regions = mutableSetOf<WorkspaceDragRegion>()
    var root: LayoutCoordinates? = null
    private var items = emptyList<WorkspaceDragEntry>()
    var target by mutableStateOf<WorkspaceDragTarget?>(null)
        private set

    fun sourceAt(position: Offset): List<WorkspaceDragEntry> {
        val point = rootPoint(position) ?: return emptyList()
        return regions
            .firstOrNull { it.source != null && it.contains(point) }
            ?.source
            ?.invoke()
            .orEmpty()
    }

    fun begin(payload: List<WorkspaceDragEntry>) {
        items = payload
    }

    fun move(position: Offset) {
        target = rootPoint(position)?.let { targetAt(it) }
    }

    fun finish(onMove: (List<WorkspaceMutationSource>, String) -> Unit) {
        val destination = target?.takeIf { it.allowed }?.directory
        val sources = items.map { it.source }
        cancel()
        destination?.let { onMove(sources, it) }
    }

    fun cancel(): Boolean {
        val active = items.isNotEmpty()
        items = emptyList()
        target = null
        return active
    }

    private fun rootPoint(position: Offset): Offset? = root?.takeIf { it.isAttached }?.localToRoot(position)

    private fun targetAt(point: Offset): WorkspaceDragTarget? {
        if (items.isEmpty()) return null
        val region = regions.firstOrNull { it.directory != null && it.contains(point) } ?: return null
        val directory = requireNotNull(region.directory)
        return WorkspaceDragTarget(region, directory, workspaceDragCanMove(items, directory))
    }
}

/** Rejects no-op moves and moving a folder into itself or a descendant before a drop. */
internal fun workspaceDragCanMove(
    items: List<WorkspaceDragEntry>,
    destination: String,
): Boolean =
    items.isNotEmpty() &&
        items.all { item ->
            val path = item.path.replace('\\', '/').trim('/')
            val directory = destination.trim('/')
            path.substringBeforeLast('/', "") != directory &&
                (item.source !is WorkspaceMutationSource.Directory || (path != directory && !directory.startsWith("$path/")))
        }

/** Joins selected source identities to the paths already present in the browser snapshot. */
internal fun workspaceDragEntries(
    sources: Map<String, WorkspaceMutationSource>,
    selected: List<WorkspaceMutationSource>,
): List<WorkspaceDragEntry> {
    val selectedSources = selected.toHashSet()
    return sources.mapNotNull { (key, source) ->
        if (source in selectedSources) WorkspaceDragEntry(source, key.substringAfter(':')) else null
    }
}

@Composable
internal fun Modifier.workspaceInternalDragRegion(
    drag: WorkspaceInternalDrag?,
    directory: String? = null,
    items: (() -> List<WorkspaceDragEntry>)? = null,
): Modifier {
    if (drag == null) return this
    val region = remember(drag) { WorkspaceDragRegion() }
    DisposableEffect(drag, region) {
        drag.regions.add(region)
        onDispose { drag.regions.remove(region) }
    }
    region.source = items
    region.directory = directory
    val target = drag.target?.takeIf { it.region === region }
    val color = if (target?.allowed == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val highlight =
        if (target == null) {
            Modifier
        } else {
            Modifier.border(2.dp, color).semantics {
                stateDescription = if (target.allowed) "Move here" else "Cannot move here"
            }
        }
    return then(highlight).onGloballyPositioned { region.coordinates = it }
}

@Composable
internal fun Modifier.workspaceInternalDrag(
    state: WorkspaceInternalDrag,
    currentDirectory: String,
    enabled: Boolean,
    onNavigate: (String) -> Unit,
    onMove: (List<WorkspaceMutationSource>, String) -> Unit,
): Modifier {
    val moveItems by rememberUpdatedState(onMove)
    val canMove by rememberUpdatedState(enabled)
    val focus = remember { FocusRequester() }
    val candidate = state.target?.takeIf { it.allowed }?.directory
    LaunchedEffect(candidate, currentDirectory) {
        if (candidate != null && candidate != currentDirectory) {
            delay(650)
            onNavigate(candidate)
        }
    }
    return onGloballyPositioned { state.root = it }
        .onPreviewKeyEvent { it.type == KeyEventType.KeyDown && it.key == Key.Escape && state.cancel() }
        .focusRequester(focus)
        .focusable()
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed || !canMove) return@awaitEachGesture
                val items = state.sourceAt(down.position)
                if (items.isEmpty()) return@awaitEachGesture
                try {
                    if (followWorkspaceDrag(down, state, items, focus) && canMove) state.finish(moveItems)
                } finally {
                    state.cancel()
                }
            }
        }
}

/** Watches movement before child scrolling takes the gesture, and leaves clicks unconsumed. */
private suspend fun AwaitPointerEventScope.followWorkspaceDrag(
    down: PointerInputChange,
    state: WorkspaceInternalDrag,
    items: List<WorkspaceDragEntry>,
    focus: FocusRequester,
): Boolean {
    var started = false
    var lastPosition = down.position
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id } ?: return false
        if (!change.pressed) {
            if (started) change.consume()
            return started
        }
        if (!started && (change.position - down.position).getDistance() >= viewConfiguration.touchSlop) {
            if (!focus.requestFocus()) return false
            state.begin(items)
            started = true
        }
        if (started) {
            // Compose can synthesize move events at the same position after hover navigation.
            if (change.position != lastPosition) state.move(change.position)
            lastPosition = change.position
            change.consume()
        }
    }
}
