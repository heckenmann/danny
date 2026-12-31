/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.interaction.*
import de.heckenmann.danny.ui.workspace.panels.*
import de.heckenmann.danny.ui.workspace.rail.*
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Renders the visible workspace panels in a single horizontally scrollable row.
 *
 * Every visible panel gets a column that spans the full row height. Every panel,
 * including the rightmost one, has a draggable resizer handle on its right edge
 * so users can resize each panel independently. The panel order can be changed
 * by dragging the panel header grip; reordering from the left rail or from the
 * panels themselves animates the row using `sh.calvin.reorderable` lazy item
 * animations.
 *
 * @param windows All workspace panels in persistent order
 * @param panelServices Services required by the individual panel bodies
 * @param onToggleWindow Callback that toggles the visibility of a panel
 * @param onReorderWindows Callback that receives all panels in their new order after a drag gesture
 * @param onResizeWindow Callback that receives an updated preferred width for a panel
 * @param minPanelWidth Minimum width for each panel in density-independent units
 * @param viewport Available workspace dimensions used by resizer math
 * @param viewportWidthPx Actual available width before rounding to whole density-independent units
 * @param autoRevealWorkspacePanels Whether to scroll newly opened panels into view
 * @param workspaceEdgeScrollingEnabled Whether hovering at an edge scrolls the workspace
 * @param modifier Modifier applied to the workspace root
 *
 * Use cases: UC-0000034, UC-0000035, UC-0000036.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ComposeSplitWorkspace(
    windows: List<ComposeWorkspaceWindow>,
    panelServices: ComposePanelServices,
    onToggleWindow: (String) -> Unit,
    onReorderWindows: (List<ComposeWorkspaceWindow>) -> Unit,
    onResizeWindow: (String, Int) -> Unit,
    minPanelWidth: Int,
    viewport: ComposeWorkspaceViewport,
    modifier: Modifier = Modifier,
    autoRevealWorkspacePanels: Boolean = true,
    workspaceEdgeScrollingEnabled: Boolean = true,
    viewportWidthPx: Int = with(LocalDensity.current) { viewport.width.dp.roundToPx() },
) {
    val visibleWindows = windows.filter { it.visible }
    val panelVisibility = updateTransition(visibleWindows.map { it.id }.toSet(), label = "workspace panel visibility")
    // Width changes must move neighbors in the same layout pass as the animated pane.
    // An independent lazy placement animation would leave them behind its growing edge.
    val animatePanelPlacement = panelVisibility.currentState == panelVisibility.targetState && !panelVisibility.isRunning
    val windowsState = rememberUpdatedState(windows)
    val resizeUpdatedState = rememberUpdatedState(onResizeWindow)
    var previewWidths by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var measuredTabPanels by remember { mutableStateOf(emptySet<String>()) }
    var activeResizePanelId by remember { mutableStateOf<String?>(null) }
    var fitPanelId by remember { mutableStateOf<String?>(null) }
    var revealPanelId by remember { mutableStateOf<String?>(null) }
    val toggleUpdatedState = rememberUpdatedState(onToggleWindow)
    val canvasSession = rememberCanvasPanelSession(panelServices.canvas, panelServices.activity)
    val canvasWorkspace =
        remember(canvasSession) {
            val revealPanel = { id: String ->
                if (windowsState.value.any { it.id == id && !it.visible }) toggleUpdatedState.value(id)
                fitPanelId = null
                revealPanelId = id
            }
            CanvasWorkspace(canvasSession, reveal = { revealPanel("canvas") }, openFiles = { revealPanel("files") })
        }
    CanvasAutoOpenEffect(panelServices.activity, panelServices.settings) {
        if (windowsState.value.none { it.id == "canvas" && it.visible }) canvasWorkspace.reveal()
    }
    val horizontalScrollState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reorderableState =
        rememberReorderableLazyListState(
            lazyListState = horizontalScrollState,
            onMove = { from, to ->
                val reordered =
                    windowsState.value.toMutableList().apply {
                        add(to.index, removeAt(from.index))
                    }
                onReorderWindows(reordered)
            },
        )
    Box(modifier = modifier.fillMaxSize()) {
        workspaceBackdrop()
        if (windows.isEmpty()) {
            emptyWorkspace()
        } else {
            val persistedWidths = rowPanelWidths(visibleWindows)
            val canvasLimit =
                with(density) {
                    workspaceFitWidth(
                        viewportWidthPx - WORKSPACE_PANEL_GAP.dp.roundToPx(),
                        visibleWindows.lastOrNull()?.id == "canvas",
                        minPanelWidth,
                    )
                }
            PreserveVisibleCanvas(horizontalScrollState) {
                if (activeResizePanelId == null && revealPanelId == null) revealPanelId = "canvas"
            }
            val widthsById =
                visibleWindows
                    .mapIndexed { index, window ->
                        window.id to (
                            previewWidths[window.id]
                                ?: persistedWidths[index].coerceAtLeast(minPanelWidth).let {
                                    if (window.id ==
                                        "canvas"
                                    ) {
                                        minOf(it, canvasLimit)
                                    } else {
                                        it
                                    }
                                }
                        )
                    }.toMap()
            val liveCanvasLimit = rememberUpdatedState(canvasLimit)
            val rowWidth = workspaceRowWidth(visibleWindows.map { widthsById.getValue(it.id) })
            val canScroll = rowWidth > viewport.width
            val activePreviewWidth = activeResizePanelId?.let(previewWidths::get)
            val positioningPanel =
                PositionWorkspacePanels(
                    windows = windows,
                    widthsById = widthsById,
                    scrollState = horizontalScrollState,
                    autoReveal = autoRevealWorkspacePanels,
                    fitPanelId = fitPanelId,
                    onFitComplete = { id -> if (fitPanelId == id) fitPanelId = null },
                    revealPanelId = revealPanelId,
                    onRevealComplete = { id -> if (revealPanelId == id) revealPanelId = null },
                )
            val positioningOrDragging =
                positioningPanel || activeResizePanelId != null || reorderableState.isAnyItemDragging
            PreserveWorkspaceReorderViewport(windows, widthsById, horizontalScrollState, positioningOrDragging)
            WorkspaceResizeAutoScrollEffect(
                activeResizePanelId = activeResizePanelId,
                activePreviewWidth = activePreviewWidth,
                viewportWidth = viewport.width,
                windows = windows,
                visibleWindows = visibleWindows,
                widthsById = widthsById,
                scrollState = horizontalScrollState,
            )
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .testTag("workspace-viewport")
                                .then(
                                    workspaceEdgeScrollModifier(
                                        scrollState = horizontalScrollState,
                                        enabled = workspaceEdgeScrollingEnabled && canScroll,
                                        panelOrder = visibleWindows.map { it.id },
                                        interactionBlocked = positioningOrDragging,
                                        isClosing = { panelServices.lifecycle.closing },
                                    ),
                                ).workspaceMouseScroll(
                                    horizontalScrollState,
                                    canScroll,
                                    scrollScope,
                                ),
                    ) {
                        LazyRow(
                            state = horizontalScrollState,
                            modifier =
                                Modifier
                                    .heightIn(
                                        max = viewport.height.coerceAtLeast(0).dp,
                                    ).fillMaxSize()
                                    .testTag("workspace-horizontal-list"),
                            contentPadding = PaddingValues(start = WORKSPACE_PANEL_GAP.dp),
                        ) {
                            items(
                                items = windows,
                                key = { it.id },
                            ) { window ->
                                splitPanelItem(
                                    state = reorderableState,
                                    window = window,
                                    visibility = panelVisibility,
                                    animatePlacement = animatePanelPlacement,
                                    canvasLimit = if (window.id == "canvas" && window.id !in previewWidths) liveCanvasLimit else null,
                                    panelServices = panelServices,
                                    canvasWorkspace = canvasWorkspace,
                                    width = widthsById[window.id] ?: window.preferredWidth.coerceAtLeast(minPanelWidth),
                                    isResizing =
                                        window.id in previewWidths ||
                                            (window.id == "canvas" && canvasLimit <= window.preferredWidth),
                                    isLast = window.id == visibleWindows.lastOrNull()?.id,
                                    onPreviewWidthChanged = { next ->
                                        activeResizePanelId = window.id
                                        fitPanelId = null
                                        previewWidths = previewWidths + (window.id to next)
                                    },
                                    onWidthCommitted = { next ->
                                        previewWidths = previewWidths - window.id
                                        if (activeResizePanelId == window.id) {
                                            activeResizePanelId = null
                                        }
                                        resizeUpdatedState.value.invoke(window.id, next)
                                    },
                                    onResizeCancelled = {
                                        previewWidths = previewWidths - window.id
                                        if (activeResizePanelId == window.id) {
                                            activeResizePanelId = null
                                        }
                                    },
                                    onCloseWindow = { onToggleWindow(window.id) },
                                    onFitWindow = {
                                        val layout = horizontalScrollState.layoutInfo
                                        val availablePx = layout.viewportEndOffset - layout.workspaceStartOffset
                                        if (availablePx > 0) {
                                            val width =
                                                density.workspaceFitWidth(
                                                    availablePx = availablePx,
                                                    isLast = window.id == visibleWindows.lastOrNull()?.id,
                                                    minPanelWidth = minPanelWidth,
                                                )
                                            if (width != window.preferredWidth) {
                                                resizeUpdatedState.value.invoke(window.id, width)
                                            }
                                            fitPanelId = window.id
                                        }
                                    },
                                    onInitialTabWidthMeasured = { measuredWidth ->
                                        if (window.id !in measuredTabPanels) {
                                            measuredTabPanels = measuredTabPanels + window.id
                                            val nextWidth = measuredWidth.coerceIn(minPanelWidth, MAX_PANEL_WIDTH)
                                            if (nextWidth > window.preferredWidth) {
                                                resizeUpdatedState.value(window.id, nextWidth)
                                            }
                                        }
                                    },
                                    minPanelWidth = minPanelWidth,
                                )
                            }
                        }
                    }
                    if (workspaceEdgeScrollingEnabled && canScroll) {
                        WorkspaceEdgeIndicators(horizontalScrollState, compact = visibleWindows.any { it.id == "canvas" })
                    }
                }
                AnimatedVisibility(
                    visible = canScroll,
                    enter = fadeIn(animationSpec = workspacePanelAnimationSpec()),
                    exit = fadeOut(animationSpec = workspacePanelAnimationSpec()),
                    label = "workspace scrollbar visibility",
                ) {
                    HorizontalScrollbar(
                        adapter = rememberWorkspaceScrollbarAdapter(horizontalScrollState, windows, widthsById),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("workspace-horizontal-scrollbar"),
                        style =
                            ScrollbarStyle(
                                minimalHeight = 16.dp,
                                thickness = 8.dp,
                                shape = RoundedCornerShape(4.dp),
                                hoverDurationMillis = 300,
                                hoverColor = MaterialTheme.colorScheme.primary,
                                unhoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0x33 / 255f),
                            ),
                    )
                }
            }
            AnimatedVisibility(
                visible = visibleWindows.isEmpty(),
                enter = fadeIn(animationSpec = workspacePanelAnimationSpec()),
                exit = fadeOut(animationSpec = workspacePanelAnimationSpec()),
                label = "empty workspace visibility",
            ) {
                emptyWorkspace()
            }
        }
    }
}
