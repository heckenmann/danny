/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace.panels
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.application.ComposeBrandingSvg
import de.heckenmann.danny.ui.application.ComposePanelServices
import de.heckenmann.danny.ui.canvas.CanvasWorkspace
import de.heckenmann.danny.ui.workspace.*
import de.heckenmann.danny.ui.workspace.interaction.*
import de.heckenmann.danny.ui.workspace.panels.*
import de.heckenmann.danny.ui.workspace.rail.*
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import kotlin.math.roundToInt

/** Renders the decorative background behind the workspace panel row. */
@Composable
internal fun workspaceBackdrop() {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0x55 / 255f))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0x1A / 255f), shape),
    ) {
        ComposeBrandingSvg(
            asset = "danny-mark.svg",
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 75.dp, y = 65.dp).size(width = 420.dp, height = 363.dp),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
            alpha = 0.18f,
        )
    }
}

/** Renders the empty state shown when no workspace panel is available. */
@Composable
internal fun emptyWorkspace() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = "No panels are open. Use the rail to choose a workspace panel.",
            color = MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Renders one reorderable workspace panel and its direct-manipulation resizer. */
@Composable
internal fun LazyItemScope.splitPanelItem(
    state: ReorderableLazyListState,
    window: ComposeWorkspaceWindow,
    visibility: Transition<Set<String>>,
    animatePlacement: Boolean,
    canvasLimit: State<Int>?,
    panelServices: ComposePanelServices,
    canvasWorkspace: CanvasWorkspace,
    width: Int,
    isResizing: Boolean,
    isLast: Boolean,
    onPreviewWidthChanged: (Int) -> Unit,
    onWidthCommitted: (Int) -> Unit,
    onResizeCancelled: () -> Unit,
    onCloseWindow: () -> Unit,
    onFitWindow: () -> Unit,
    onInitialTabWidthMeasured: (Int) -> Unit,
    minPanelWidth: Int,
) {
    val targetWidth = width.coerceAtLeast(minPanelWidth).dp
    val renderedWidth =
        if (isResizing) {
            targetWidth
        } else {
            animateDpAsState(
                targetValue = targetWidth,
                animationSpec = workspacePanelAnimationSpec(),
                label = "workspace panel width",
            ).value
        }
    val renderedWidthUnits = renderedWidth.value.roundToInt()
    val preferred = if (isResizing) window.preferredWidth.coerceAtLeast(minPanelWidth) else renderedWidthUnits
    ReorderableItem(
        state = state,
        key = window.id,
        modifier = Modifier.testTag("workspace-panel-${window.id}"),
        animateItemModifier = if (animatePlacement) Modifier.animateItem() else Modifier,
    ) { isDragging ->
        WorkspacePanelVisibility(visibility, window.id) {
            Row(
                modifier =
                    Modifier
                        .padding(vertical = WORKSPACE_PANEL_GAP.dp)
                        .fillMaxHeight(),
            ) {
                SplitPanelContent(
                    window = window,
                    panelServices = panelServices,
                    canvasWorkspace = canvasWorkspace,
                    isDragging = isDragging,
                    width = renderedWidthUnits,
                    onCloseWindow = onCloseWindow,
                    onFitWindow = onFitWindow,
                    onInitialTabWidthMeasured = onInitialTabWidthMeasured,
                    minPanelWidth = minPanelWidth,
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .fitCanvasWidth(canvasLimit, preferred)
                            .testTag("workspace-panel-content-${window.id}"),
                )
                panelResizer(
                    currentWidth = width,
                    onPreviewWidthChanged = onPreviewWidthChanged,
                    onWidthCommitted = onWidthCommitted,
                    onCancelled = onResizeCancelled,
                    minPanelWidth = minPanelWidth,
                    modifier = Modifier.testTag("workspace-panel-resizer-${window.id}"),
                )
                if (!isLast) {
                    Spacer(modifier = Modifier.width(WORKSPACE_PANEL_GAP.dp))
                }
            }
        }
    }
}

// Read the live limit during measurement because LazyRow can reuse the previous composition.
private fun Modifier.fitCanvasWidth(
    limit: State<Int>?,
    preferred: Int,
): Modifier {
    if (limit == null) return this
    return layout { measurable, constraints ->
        val px = minOf(limit.value, preferred).dp.roundToPx()
        val panel = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
        layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
    }
}
