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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeModalRequester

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
) {
    val downloadsByDirectory = downloads.groupBy { it.relativePath.replace('\\', '/').substringBeforeLast('/', "") }
    val currentDownloads = if (crossFolderSearch) downloads else downloadsByDirectory[currentDirectory].orEmpty()
    val shownDirectories = listing.directories
    val rows = remember(visibleFiles, currentDownloads, sort) { workspaceTransferRows(visibleFiles, currentDownloads, sort) }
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
    val sources = workspaceResultSources(shownDirectories, rows)
    val actionable = remember(sources) { sources.keys.toList() }
    val visibleKeys = (actionable + rows.map { it.key }).toSet()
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
        val selectionState = rememberResultSelection(visibleKeys, rows)
        val selectedKeys = selectionState.value.keys
        val roots = remember(sources, selectedKeys) { workspaceSelectionRoots(sources, selectedKeys) }

        val byteCounts = rememberResultCounts(selectedKeys, roots, allFiles, rows)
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
        val download = entry.download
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
    rows: List<WorkspaceTransferRow>,
): androidx.compose.runtime.MutableState<WorkspaceBrowserSelection> {
    val selectionState = remember { mutableStateOf(WorkspaceBrowserSelection()) }
    var selection by selectionState
    var previousTransfers by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(visibleKeys) {
        val completed = previousTransfers[selection.keys.singleOrNull()]
        selection =
            if (completed != null && completed in visibleKeys && selection.anchor !in visibleKeys) {
                WorkspaceBrowserSelection(setOf(completed), completed)
            } else {
                selection.retainVisible(visibleKeys)
            }
        previousTransfers = rows.filter { it.download != null }.associate { it.key to workspaceFileSelectionKey(it.path) }
    }

    return selectionState
}

@Composable
internal fun rememberResultCounts(
    selectedKeys: Set<String>,
    roots: List<WorkspaceMutationSource>,
    allFiles: List<WorkspaceFile>,
    rows: List<WorkspaceTransferRow>,
): WorkspaceResultByteCounts {
    val sizes = remember(allFiles) { lazy { workspaceSourceSizes(allFiles) } }
    val managedBytes by androidx.compose.runtime.produceState(0L, sizes, roots) {
        value =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                roots.sumOf { sizes.value[it] ?: 0L }
            }
    }
    val byteCounts by androidx.compose.runtime.produceState(WorkspaceResultByteCounts(0, 0), selectedKeys, managedBytes, rows) {
        value =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                workspaceResultByteCounts(selectedKeys, managedBytes, rows)
            }
    }

    return byteCounts
}
