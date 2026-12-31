/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.DownloadActivityStatus
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import java.util.concurrent.atomic.AtomicReference

/** Renders the filtered folder contents and delegates each row action to the browser panel. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun WorkspaceFileResults(
    listing: WorkspaceBrowserListing,
    visibleFiles: List<WorkspaceFile>,
    allFiles: List<WorkspaceFile> = visibleFiles,
    initialLoading: Boolean = false,
    searchActive: Boolean = false,
    currentDirectory: String,
    downloads: List<WorkspaceDownload>,
    crossFolderSearch: Boolean,
    downloadControls: WorkspaceDownloadControls,
    sort: WorkspaceBrowserSort,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenCanvas: (WorkspaceFile) -> Unit,
    onImportSvg: (WorkspaceFile) -> Unit,
    onSaveAs: ((WorkspaceFile) -> Unit)?,
    onOpenWith: ((WorkspaceFile) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onPreviewPdf: ((WorkspaceFile) -> Unit)? = null,
    onPreviewImage: ((WorkspaceFile) -> Unit)? = null,
    pendingImports: List<WorkspacePendingImport> = emptyList(),
    onCancelImport: () -> Unit = {},
    onDismissImport: (Int) -> Unit = {},
    onDropFiles: (String, List<java.io.File>) -> Unit = { _, _ -> },
    canDropFiles: Boolean = false,
    commands: WorkspaceBatchCommands = rememberWorkspaceBatchCommands(workspaceFileService, modalRequester, refresh, setStatus),
    internalDrag: WorkspaceInternalDrag? = null,
    activityPort: ActivityPort? = null,
) {
    val downloadsByDirectory = downloads.groupBy { it.relativePath.replace('\\', '/').substringBeforeLast('/', "") }
    val currentDownloads = if (crossFolderSearch) downloads else downloadsByDirectory[currentDirectory].orEmpty()
    val shownDirectories = listing.directories
    // Byte progress and pause state change the row content, not the order or selection index.
    val order = currentDownloads.map { Triple(it.id, it.relativePath, it.totalBytes) }
    val rows = remember(visibleFiles, order, sort) { workspaceTransferRows(visibleFiles, currentDownloads, sort) }
    val fileActions =
        WorkspaceResultFileActions(
            workspaceFileService,
            modalRequester,
            refresh,
            setStatus,
            onOpenCanvas,
            onImportSvg,
            onSaveAs,
            onOpenWith,
            onPreviewPdf,
            onPreviewImage,
        )
    val sources = remember(shownDirectories, rows) { workspaceResultSources(shownDirectories, rows) }
    val actionable = remember(shownDirectories, rows) { sources.keys.toList() }
    val visibleKeys = remember(actionable, rows) { (actionable + rows.map { it.key }).toSet() }
    WorkspaceFileResultContent(
        listing = listing,
        allFiles = allFiles,
        initialLoading = initialLoading,
        searchActive = searchActive,
        currentDirectory = currentDirectory,
        currentDownloads = currentDownloads,
        downloadsByDirectory = downloadsByDirectory,
        shownDirectories = shownDirectories,
        rows = rows,
        pendingImports = pendingImports,
        crossFolderSearch = crossFolderSearch,
        downloadControls = downloadControls,
        fileActions = fileActions,
        sources = sources,
        actionable = actionable,
        visibleKeys = visibleKeys,
        activityPort = activityPort,
        commands = commands,
        canDropFiles = canDropFiles,
        onDropFiles = onDropFiles,
        onOpenDirectory = onOpenDirectory,
        onCancelImport = onCancelImport,
        onDismissImport = onDismissImport,
        refresh = refresh,
        setStatus = setStatus,
        internalDrag = internalDrag,
        modifier = modifier,
    )
}

@Composable
private fun WorkspaceFileResultContent(
    listing: WorkspaceBrowserListing,
    allFiles: List<WorkspaceFile>,
    initialLoading: Boolean,
    searchActive: Boolean,
    currentDirectory: String,
    currentDownloads: List<WorkspaceDownload>,
    downloadsByDirectory: Map<String, List<WorkspaceDownload>>,
    shownDirectories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
    pendingImports: List<WorkspacePendingImport>,
    crossFolderSearch: Boolean,
    downloadControls: WorkspaceDownloadControls,
    fileActions: WorkspaceResultFileActions,
    sources: Map<String, WorkspaceMutationSource>,
    actionable: List<String>,
    visibleKeys: Set<String>,
    activityPort: ActivityPort?,
    commands: WorkspaceBatchCommands,
    canDropFiles: Boolean,
    onDropFiles: (String, List<java.io.File>) -> Unit,
    onOpenDirectory: (String) -> Unit,
    onCancelImport: () -> Unit,
    onDismissImport: (Int) -> Unit,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
    internalDrag: WorkspaceInternalDrag?,
    modifier: Modifier,
) {
    key(currentDirectory) {
        val selectionState = rememberResultSelection(visibleKeys, activityPort)
        val selectedKeys = selectionState.value.keys
        val roots = remember(sources, actionable, selectedKeys) { workspaceSelectionRoots(sources, selectedKeys) }

        val byId = currentDownloads.associateBy { it.id }
        val byteCounts = rememberResultCounts(selectedKeys, roots, allFiles, rows, byId)
        WorkspaceResultViewport(
            modifier.workspaceResultShortcuts(selectionState, actionable, currentDirectory, commands) { roots },
            toolbar = { WorkspaceBatchToolbar(roots, currentDirectory, commands) },
            summary = {
                WorkspaceResultSummary(
                    itemCount = shownDirectories.size + rows.size + pendingImports.count { it.directory == currentDirectory },
                    selectedCount = selectedKeys.size,
                    selectedBytes = byteCounts.selected,
                    visibleBytes = byteCounts.visible,
                    activeDownloadCount = currentDownloads.count { it.state != WorkspaceDownloadState.FAILED },
                    failedDownloadCount = currentDownloads.count { it.state == WorkspaceDownloadState.FAILED },
                )
            },
        ) {
            workspacePendingResults(
                pendingImports,
                currentDirectory,
                shownDirectories,
                rows,
                crossFolderSearch,
                listing,
                initialLoading,
                searchActive,
                onCancelImport,
                onDismissImport,
            )
            workspaceDirectoryResults(
                shownDirectories,
                downloadsByDirectory,
                selectionState,
                sources,
                actionable,
                roots,
                commands,
                onOpenDirectory,
                canDropFiles,
                onDropFiles,
                internalDrag,
            )
            workspaceFileRows(
                byId,
                rows,
                downloadControls,
                fileActions,
                selectionState,
                sources,
                actionable,
                roots,
                commands,
                crossFolderSearch,
                internalDrag,
            )
        }
    }
}

/** Summarizes the managed and transferred bytes represented by the result list. */
private fun LazyListScope.workspaceFileRows(
    byId: Map<String, WorkspaceDownload>,
    rows: List<WorkspaceTransferRow>,
    downloads: WorkspaceDownloadControls,
    actions: WorkspaceResultFileActions,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    sources: Map<String, WorkspaceMutationSource>,
    orderedKeys: List<String>,
    roots: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    showRelativePath: Boolean,
    internalDrag: WorkspaceInternalDrag?,
) {
    items(rows, key = { it.key }) { entry ->
        val download = entry.downloadId?.let(byId::getValue)
        val file = entry.file
        if (download != null) {
            WorkspaceResultTransferRow(download, downloads, actions.files, selection, showRelativePath)
        } else if (file != null) {
            val rowKey = workspaceFileSelectionKey(file.relativePath)
            val targets =
                if (rowKey in
                    selection.value.keys
                ) {
                    roots
                } else {
                    listOf(WorkspaceMutationSource.File(file.id))
                }
            WorkspaceResultFileRow(
                file,
                actions,
                targets,
                commands,
                selection,
                orderedKeys,
                showRelativePath,
                Modifier.workspaceInternalDragRegion(internalDrag) { workspaceDragEntries(sources, targets) },
            )
        }
    }
}

private fun LazyListScope.workspacePendingResults(
    pending: List<WorkspacePendingImport>,
    directory: String,
    directories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
    crossFolderSearch: Boolean,
    listing: WorkspaceBrowserListing,
    initialLoading: Boolean,
    searchActive: Boolean,
    onCancel: () -> Unit,
    onDismiss: (Int) -> Unit,
) {
    if (initialLoading) {
        items(5, key = { "loading:$it" }) { index -> WorkspaceLoadingRow(index) }
        return
    }
    val visible = pending.filter { it.directory == directory }
    items(visible, key = { "import:${it.index}" }) { WorkspacePendingImportRow(it, onCancel) { onDismiss(it.index) } }
    workspaceEmptyResultIfNeeded(directories, rows, crossFolderSearch, listing, searchActive, visible.isNotEmpty())
}

internal fun workspaceFileSelectionKey(path: String): String = "file:${path.replace('\\', '/')}"

@Composable
private fun rememberResultSelection(
    visibleKeys: Set<String>,
    activityPort: ActivityPort?,
): androidx.compose.runtime.MutableState<WorkspaceBrowserSelection> {
    val selectionState = remember { mutableStateOf(WorkspaceBrowserSelection()) }
    var selection by selectionState
    val selected = selection.keys.singleOrNull()?.takeIf { it.startsWith("download:") }
    val completed = remember(selected, activityPort) { AtomicReference<String?>(null) }
    DisposableEffect(selected, activityPort) {
        // A disappearing job can also mean cancellation. Only trust its own published path.
        val handle =
            if (selected == null) {
                null
            } else {
                activityPort?.addDownloadListener { event ->
                    if (selected == "download:${event.id}" && event.status == DownloadActivityStatus.COMPLETED) {
                        completed.set(workspaceFileSelectionKey(event.relativePath))
                    }
                }
            }
        onDispose { handle?.close() }
    }
    LaunchedEffect(visibleKeys) {
        val destination = completed.get()
        selection =
            if (destination != null && destination in visibleKeys && selected !in visibleKeys && selection.anchor == selected) {
                WorkspaceBrowserSelection(setOf(destination), destination)
            } else {
                selection.retainVisible(visibleKeys)
            }
    }

    return selectionState
}
