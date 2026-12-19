/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.CanvasChangeActor
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CanvasSnapshot
import de.heckenmann.danny.protocol.CanvasSvgImportResult
import de.heckenmann.danny.protocol.CanvasViewState
import de.heckenmann.danny.ui.components.toUiErrorMessage
import de.heckenmann.danny.ui.status.ToolEventRefreshEffect
import io.ak1.drawbox.domain.model.Mode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class CanvasWorkspace(
    val session: CanvasPanelSession,
    val reveal: () -> Unit,
    val openFiles: () -> Unit,
)

@Composable
internal fun rememberCanvasPanelSession(
    canvas: CanvasPort,
    activity: ActivityPort,
): CanvasPanelSession {
    val scope = rememberCoroutineScope()
    val session = remember(canvas, scope) { CanvasPanelSession(canvas, scope) }
    ToolEventRefreshEffect(activity, setOf("canvas"), onRefresh = session::refresh)
    return session
}

internal class CanvasPanelSession(
    private val canvas: CanvasPort,
    private val scope: CoroutineScope,
) {
    private val operations = Mutex()
    private var pending by mutableStateOf(0)
    private var gridOverride by mutableStateOf<Boolean?>(null)

    val editor = DrawBoxGestures()
    var mode: Mode by mutableStateOf(Mode.SELECT)
    var snapshot: CanvasSnapshot? by mutableStateOf(null)
        private set
    var status by mutableStateOf("Loading canvas…")
        private set
    var changedModelFigureIds by mutableStateOf<List<String>>(emptyList())
        private set

    val busy: Boolean
        get() = pending > 0

    val editable: Boolean
        get() = !busy && snapshot != null

    val gridVisible: Boolean
        get() = gridOverride ?: snapshot?.gridVisible ?: true

    private var lastViewSequence by mutableStateOf(0L)

    @Volatile
    private var lastReportedView: CanvasViewState? = null

    suspend fun observeView() {
        snapshotFlow {
            val current = snapshot ?: return@snapshotFlow null
            if (current.viewGeneration == 0L || editor.gestureActive || current.revision != editor.revision) return@snapshotFlow null
            val viewport = editor.state.viewport
            val activeMode =
                when (mode) {
                    Mode.PEN -> "PEN"
                    Mode.PAN -> "PAN"
                    Mode.ARROW -> "ARROW"
                    else -> "SELECT"
                }
            CanvasViewState(
                current.viewGeneration,
                lastViewSequence,
                viewport.scale,
                viewport.offset.x,
                viewport.offset.y,
                gridVisible,
                activeMode,
                editor.viewportSize.width,
                editor.viewportSize.height,
                editor.viewportSize.width > 0 && editor.viewportSize.height > 0,
            )
        }.filterNotNull().distinctUntilChanged().conflate().collect { view ->
            try {
                withContext(Dispatchers.IO) { canvas.reportView(view) }
                lastReportedView = view
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                status = failure.toUiErrorMessage()
            }
        }
    }

    fun reportHiddenView() {
        val view = lastReportedView ?: return
        scope.launch(Dispatchers.IO) {
            try {
                canvas.reportView(view.copy(visible = false))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Hiding the panel must not fail the composition cleanup path.
            }
        }
    }

    suspend fun applyViewRequests(
        snapshot: CanvasSnapshot,
        padding: Float,
    ) {
        for (request in snapshot.viewRequests) {
            if (request.sequence <= lastViewSequence) continue
            if (editor.gestureActive) return
            when (request.action) {
                "zoomIn" -> editor.zoomBy(1.25f)
                "zoomOut" -> editor.zoomBy(0.8f)
                "panBy" -> editor.panBy(request.deltaX.toFloat(), request.deltaY.toFloat())
                "fitDrawing" -> if (!editor.fitDrawing(padding)) return
                "resetView" -> editor.resetView()
                "showGrid" -> gridOverride = true
                "hideGrid" -> gridOverride = false
                "selectMode" -> mode = Mode.SELECT
                "penMode" -> mode = Mode.PEN
                "panMode" -> mode = Mode.PAN
                "connectorMode" -> mode = Mode.ARROW
            }
            lastViewSequence = request.sequence
        }
    }

    fun toggleGrid() {
        gridOverride = !gridVisible
    }

    fun refresh() = mutate(canvas::snapshot)

    fun locateModelChanges() {
        val current = snapshot ?: return
        val indices = current.figures.mapIndexedNotNull { index, figure -> index.takeIf { figure.id in changedModelFigureIds } }.toSet()
        changedModelFigureIds = emptyList()
        if (indices.isNotEmpty()) mutate { canvas.selectFigures(indices) }
    }

    fun loadIfNeeded() {
        if (snapshot != null) return
        submit(operation = { canvas.snapshot() }, accept = ::showSnapshot, shouldRun = { snapshot == null })
    }

    fun openDocument(
        fileId: String,
        onOpened: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        submit(
            operation = { canvas.openDocument(fileId, null) },
            accept = { next ->
                editor.resetView()
                showSnapshot(next)
                onOpened()
            },
            fail = onFailure,
        )
    }

    fun mutate(operation: () -> CanvasSnapshot) {
        submit(
            operation = {
                try {
                    operation()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // A rejected gesture can mean the agent changed the scene in the meantime.
                    val latest = runCatching { canvas.snapshot() }.getOrNull()
                    if (latest != null) withContext(Dispatchers.Main) { showSnapshot(latest) }
                    throw failure
                }
            },
            accept = ::showSnapshot,
        )
    }

    fun importSvg(readSource: () -> String) {
        submit(
            operation = { canvas.importSvg(readSource()) },
            accept = { result: CanvasSvgImportResult ->
                showSnapshot(result.snapshot)
                status =
                    if (result.warnings.isEmpty()) {
                        "Imported SVG with ${result.snapshot.figureCount} figures"
                    } else {
                        SVG_WARNING_PREFIX + result.warnings.joinToString("\n")
                    }
            },
            progress = "Importing SVG…",
        )
    }

    fun save(
        progress: String,
        operation: () -> String,
    ) {
        submit(operation = { operation() }, accept = { path -> status = "Saved $path" }, progress = progress)
    }

    private fun showSnapshot(next: CanvasSnapshot) {
        val previousDocumentId = snapshot?.documentId
        val previousChange = snapshot?.latestChange
        val change = next.latestChange
        val newModelChange =
            change?.takeIf {
                it.actor == CanvasChangeActor.MODEL &&
                    (snapshot == null || previousDocumentId == it.documentId) &&
                    (previousChange == null || previousChange.documentId != it.documentId || previousChange.sequence < it.sequence)
            }
        if (snapshot?.viewGeneration != next.viewGeneration) {
            val view = next.appliedView
            lastViewSequence = view?.appliedSequence ?: 0L
            if (view == null) {
                editor.resetView()
            } else {
                editor.restoreView(view)
                gridOverride = view.gridVisible
                mode =
                    when (view.mode) {
                        "PEN" -> Mode.PEN
                        "PAN" -> Mode.PAN
                        "ARROW" -> Mode.ARROW
                        else -> Mode.SELECT
                    }
            }
        }
        snapshot = next
        val count = next.selectedFigureIndices.size
        if (newModelChange != null) {
            changedModelFigureIds = newModelChange.affectedIds - newModelChange.removedIds.toSet()
            status = "Model ${newModelChange.operation}: ${newModelChange.affectedIds.size} layer(s) changed"
        } else {
            status = if (count == 0) "Figures: ${next.figureCount}" else "Figures: ${next.figureCount} · selected $count"
        }
    }

    private fun <T> submit(
        operation: suspend () -> T,
        accept: (T) -> Unit,
        fail: (String) -> Unit = { status = it },
        shouldRun: () -> Boolean = { true },
        progress: String? = null,
    ) {
        pending++
        scope.launch {
            try {
                operations.withLock {
                    if (!shouldRun()) return@withLock
                    try {
                        if (progress != null) status = progress
                        accept(withContext(Dispatchers.IO) { operation() })
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        fail(failure.toUiErrorMessage())
                    }
                }
            } finally {
                pending--
            }
        }
    }
}
