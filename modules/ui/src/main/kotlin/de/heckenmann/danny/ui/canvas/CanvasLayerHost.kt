/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.CanvasEdit
import de.heckenmann.danny.protocol.CanvasFigureNameEdit
import de.heckenmann.danny.protocol.CanvasLayerMove
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.components.ActionIconButton

@Composable
internal fun CanvasLayerHost(
    snapshot: CanvasSnapshot?,
    session: CanvasPanelSession,
    canvasOperations: CanvasPort,
    workspaceFileService: WorkspaceFilePort,
    layersOpen: Boolean,
    onCloseLayers: () -> Unit,
    recentStroke: String,
    onEdit: (CanvasEdit) -> Unit,
    textEditRequest: CanvasTextEditRequest?,
    onStartTextEdit: (String) -> Unit,
    onFinishTextEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val editor = session.editor
    var layerPanelWidth by remember(session) { mutableFloatStateOf(DEFAULT_LAYER_PANEL_WIDTH) }
    BoxWithConstraints(modifier) {
        val compact = maxWidth < 640.dp
        val maxLayerPanelWidth = (maxWidth - MIN_CANVAS_SURFACE_WIDTH - LAYER_PANEL_GAP - LAYER_RESIZER_WIDTH).value
        val visibleLayerPanelWidth =
            layerPanelWidth.coerceIn(
                MIN_LAYER_PANEL_WIDTH,
                maxLayerPanelWidth.coerceAtLeast(MIN_LAYER_PANEL_WIDTH),
            )
        val selectLayer: (Set<String>, Boolean) -> Unit = { ids, toggle ->
            val current =
                snapshot
                    ?.selectedFigureIndices
                    ?.mapNotNullTo(linkedSetOf()) { index -> snapshot.figures.getOrNull(index)?.id }
                    .orEmpty()
            val next =
                if (toggle) {
                    if (ids.all(current::contains)) current - ids else current + ids
                } else {
                    ids
                }
            snapshot?.takeIf { next != current }?.let { currentSnapshot ->
                onEdit(
                    CanvasEdit(
                        revision = currentSnapshot.revision,
                        documentId = currentSnapshot.documentId,
                        selectionIds = next,
                    ),
                )
            }
        }
        val moveLayer = { revision: Long, documentId: String?, ids: Set<String>, beforeId: String? ->
            session.mutate {
                canvasOperations.applyEdit(
                    CanvasEdit(
                        revision = revision,
                        documentId = documentId,
                        selectionIds = ids,
                        layerMove = CanvasLayerMove(beforeId),
                    ),
                )
            }
        }
        val renameLayer = { revision: Long, documentId: String?, id: String, name: String? ->
            session.mutate {
                canvasOperations.applyEdit(
                    CanvasEdit(
                        revision = revision,
                        documentId = documentId,
                        nameChanges = listOf(CanvasFigureNameEdit(id, name)),
                    ),
                )
            }
        }
        if (snapshot != null) {
            if (layersOpen && !compact) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CanvasLayerManager(
                        snapshot,
                        session.editable,
                        selectLayer,
                        moveLayer,
                        renameLayer,
                        null,
                        Modifier.width(visibleLayerPanelWidth.dp).fillMaxHeight(),
                    )
                    CanvasLayerWidthResizer(
                        width = visibleLayerPanelWidth,
                        minWidth = MIN_LAYER_PANEL_WIDTH,
                        maxWidth = maxLayerPanelWidth.coerceAtLeast(MIN_LAYER_PANEL_WIDTH),
                        onWidthChange = { layerPanelWidth = it },
                    )
                    CanvasSurface(
                        snapshot = snapshot,
                        workspace = workspaceFileService,
                        mode = session.mode,
                        editable = session.editable,
                        onEdit = onEdit,
                        textEditRequest = textEditRequest,
                        onStartTextEdit = onStartTextEdit,
                        onFinishTextEdit = onFinishTextEdit,
                        onStroke = { points, width, revision ->
                            session.mutate { canvasOperations.drawStroke(points, recentStroke, width.toDouble(), revision) }
                        },
                        onConnector = { edit -> session.mutate { canvasOperations.applyConnectorEdit(edit) } },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        editor = editor,
                        gridVisible = session.gridVisible,
                    )
                }
            } else {
                CanvasSurface(
                    snapshot = snapshot,
                    workspace = workspaceFileService,
                    mode = session.mode,
                    editable = session.editable,
                    onEdit = onEdit,
                    textEditRequest = textEditRequest,
                    onStartTextEdit = onStartTextEdit,
                    onFinishTextEdit = onFinishTextEdit,
                    onStroke = { points, width, revision ->
                        session.mutate { canvasOperations.drawStroke(points, recentStroke, width.toDouble(), revision) }
                    },
                    onConnector = { edit -> session.mutate { canvasOperations.applyConnectorEdit(edit) } },
                    modifier = Modifier.fillMaxSize(),
                    editor = editor,
                    gridVisible = session.gridVisible,
                )
            }
            if (layersOpen && compact) {
                CanvasLayerDialog(snapshot, session.editable, selectLayer, moveLayer, renameLayer, onCloseLayers)
            }
        } else {
            Box(Modifier.fillMaxSize().canvasSurfaceFrame(), contentAlignment = Alignment.Center) {
                if (session.busy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    ActionIconButton(Icons.Filled.Refresh, "Retry loading canvas", onClick = session::loadIfNeeded)
                }
            }
        }
    }
}

private const val DEFAULT_LAYER_PANEL_WIDTH = 280f
private const val MIN_LAYER_PANEL_WIDTH = 180f
private val MIN_CANVAS_SURFACE_WIDTH = 260.dp
private val LAYER_PANEL_GAP = 16.dp
private val LAYER_RESIZER_WIDTH = 12.dp
