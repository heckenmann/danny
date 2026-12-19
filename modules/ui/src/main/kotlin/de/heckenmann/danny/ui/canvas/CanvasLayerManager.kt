/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.heckenmann.danny.protocol.CanvasFigureSnapshot
import de.heckenmann.danny.protocol.CanvasSnapshot
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun CanvasLayerManager(
    snapshot: CanvasSnapshot,
    editable: Boolean,
    onSelect: (Set<String>, Boolean) -> Unit,
    onMove: (Long, String?, Set<String>, String?) -> Unit,
    onRename: (Long, String?, String, String?) -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val actualLayers = remember(snapshot.documentId, snapshot.figures) { snapshot.canvasLayers() }
    var draft by remember(snapshot.documentId) { mutableStateOf(actualLayers) }
    var dragRevision by remember { mutableStateOf<Long?>(null) }
    var dragDocumentId by remember { mutableStateOf<String?>(null) }
    var originalOrder by remember { mutableStateOf<List<CanvasLayerRow>>(emptyList()) }
    var draggedLayerId by remember { mutableStateOf<String?>(null) }
    var dragSelectionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var cancelled by remember { mutableStateOf(false) }
    var insertionIndex by remember { mutableStateOf<Int?>(null) }
    var renamingFigure by remember { mutableStateOf<CanvasFigureSnapshot?>(null) }

    LaunchedEffect(snapshot.revision, snapshot.documentId, actualLayers) {
        if (dragRevision != null && (snapshot.revision != dragRevision || snapshot.documentId != dragDocumentId)) {
            cancelled = true
            insertionIndex = null
            dragRevision = null
        }
        if (dragRevision == null) draft = actualLayers
    }

    val listState = rememberLazyListState()
    val reorderableState =
        rememberReorderableLazyListState(listState) { from, to ->
            if (!cancelled) {
                draft = draft.moveSelection(from.index, to.index, dragSelectionIds)
                insertionIndex = draft.indexOfFirst { row -> row.figureIds.any(dragSelectionIds::contains) }.takeIf { it >= 0 } ?: to.index
            }
        }
    val selectedIds =
        snapshot.selectedFigureIndices.mapNotNullTo(linkedSetOf()) { index -> snapshot.figures.getOrNull(index)?.id }
    val moving = reorderableState.isAnyItemDragging
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(selectedIds, draft, dragRevision) {
        if (dragRevision == null && selectedIds.isNotEmpty()) {
            val selectedIndex = draft.indexOfFirst { row -> row.figureIds.any(selectedIds::contains) }
            if (selectedIndex >= 0) listState.animateScrollToItem(selectedIndex)
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .testTag("Canvas layer manager")
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && dragRevision != null) {
                    cancelled = true
                    draft = originalOrder
                    insertionIndex = null
                    true
                } else {
                    false
                }
            }.focusRequester(focusRequester)
            .focusable(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Layers", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (selectedIds.isNotEmpty()) {
                Text(
                    "${selectedIds.size} selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            onClose?.let { close ->
                IconButton(onClick = close) {
                    Icon(Icons.Filled.Close, contentDescription = "Close layers")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (draft.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No canvas elements", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(draft, key = { _, layer -> layer.id }) { index, layer ->
                    if (moving && insertionIndex == index) LayerInsertionMarker()
                    ReorderableItem(reorderableState, key = layer.id) { isDragging ->
                        val rowIsSelected = layer.figureIds.any(selectedIds::contains)
                        val movingIds = if (rowIsSelected) selectedIds else layer.figureIds.toSet()
                        val selectedIndices =
                            draft.mapIndexedNotNull { rowIndex, row ->
                                rowIndex.takeIf { row.figureIds.any(movingIds::contains) }
                            }
                        val movingIndex =
                            when {
                                !rowIsSelected -> index
                                selectedIndices.isEmpty() -> index
                                else -> selectedIndices.first()
                            }
                        val movingLastIndex = selectedIndices.lastOrNull() ?: index
                        val move = { towardFront: Boolean ->
                            val sourceIndex = if (towardFront) movingIndex else movingLastIndex
                            val targetIndex = sourceIndex + if (towardFront) -1 else 1
                            if (targetIndex in draft.indices) {
                                val movedOrder = draft.moveSelection(sourceIndex, targetIndex, movingIds)
                                val movedRowId = draft[sourceIndex].id
                                onMove(
                                    snapshot.revision,
                                    snapshot.documentId,
                                    movingIds,
                                    movedOrder.beforeFigureId(movedRowId, movingIds),
                                )
                            }
                        }
                        CanvasLayerRow(
                            layer = layer,
                            selected = layer.figureIds.any(selectedIds::contains),
                            editable = editable,
                            canMoveUp = if (rowIsSelected) movingIndex > 0 else index > 0,
                            canMoveDown = if (rowIsSelected) movingLastIndex < draft.lastIndex else index < draft.lastIndex,
                            onSelect = { toggle -> onSelect(layer.figureIds.toSet(), toggle) },
                            onMoveUp = { move(true) },
                            onMoveDown = { move(false) },
                            onRename =
                                layer.figureIds.singleOrNull()?.let { id ->
                                    snapshot.figures.firstOrNull { it.id == id }?.let { figure -> { renamingFigure = figure } }
                                },
                            handleModifier =
                                Modifier.draggableHandle(
                                    enabled = editable,
                                    onDragStarted = {
                                        focusRequester.requestFocus()
                                        val rowIsSelected = layer.figureIds.any(selectedIds::contains)
                                        val currentSelection =
                                            if (rowIsSelected) {
                                                actualLayers
                                                    .filter { row ->
                                                        row.figureIds.any(selectedIds::contains)
                                                    }.flatMapTo(linkedSetOf(), CanvasLayerRow::figureIds)
                                            } else {
                                                layer.figureIds.toSet()
                                            }
                                        if (!rowIsSelected) onSelect(layer.figureIds.toSet(), false)
                                        originalOrder = actualLayers
                                        draft = actualLayers
                                        dragRevision = snapshot.revision
                                        dragDocumentId = snapshot.documentId
                                        draggedLayerId = layer.id
                                        dragSelectionIds = currentSelection
                                        cancelled = false
                                        insertionIndex =
                                            actualLayers
                                                .indexOfFirst { row ->
                                                    row.figureIds.any(currentSelection::contains)
                                                }.takeIf { it >= 0 }
                                    },
                                    onDragStopped = {
                                        val revision = dragRevision
                                        val id = draggedLayerId
                                        if (!cancelled && revision != null && id != null && draft != originalOrder) {
                                            onMove(revision, dragDocumentId, dragSelectionIds, draft.beforeFigureId(id, dragSelectionIds))
                                        } else if (cancelled) {
                                            draft = originalOrder
                                        }
                                        insertionIndex = null
                                        dragRevision = null
                                        dragDocumentId = null
                                        draggedLayerId = null
                                        dragSelectionIds = emptySet()
                                        cancelled = false
                                    },
                                ),
                            dragging = isDragging,
                        )
                    }
                }
                if (moving && insertionIndex == draft.size) item { LayerInsertionMarker() }
            }
        }
    }
    renamingFigure?.let { figure ->
        CanvasLayerRenameDialog(
            currentName = figure.displayName.orEmpty(),
            label = figure.layerLabel(),
            onDismiss = { renamingFigure = null },
            onSave = { value ->
                onRename(snapshot.revision, snapshot.documentId, figure.id, value)
                renamingFigure = null
            },
        )
    }
}

@Composable
internal fun CanvasLayerDialog(
    snapshot: CanvasSnapshot,
    editable: Boolean,
    onSelect: (Set<String>, Boolean) -> Unit,
    onMove: (Long, String?, Set<String>, String?) -> Unit,
    onRename: (Long, String?, String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val maxPanelWidth = ((maxWidth * 0.92f) - LAYER_DIALOG_RESIZER_WIDTH).value.coerceAtLeast(1f)
            val minPanelWidth = MIN_LAYER_DIALOG_WIDTH.coerceAtMost(maxPanelWidth)
            var panelWidth by remember { mutableFloatStateOf(DEFAULT_LAYER_DIALOG_WIDTH) }
            val visiblePanelWidth = panelWidth.coerceIn(minPanelWidth, maxPanelWidth)
            Surface(
                Modifier
                    .width((visiblePanelWidth + LAYER_DIALOG_RESIZER_WIDTH.value).dp)
                    .fillMaxHeight(0.82f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 12.dp,
            ) {
                Row {
                    CanvasLayerManager(
                        snapshot,
                        editable,
                        onSelect,
                        onMove,
                        onRename,
                        onDismiss,
                        Modifier.width(visiblePanelWidth.dp).fillMaxHeight(),
                    )
                    CanvasLayerWidthResizer(
                        width = visiblePanelWidth,
                        minWidth = minPanelWidth,
                        maxWidth = maxPanelWidth,
                        onWidthChange = { panelWidth = it },
                    )
                }
            }
        }
    }
}

private const val DEFAULT_LAYER_DIALOG_WIDTH = 408f
private const val MIN_LAYER_DIALOG_WIDTH = 180f
private val LAYER_DIALOG_RESIZER_WIDTH = 12.dp
