/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.components.PanelEmptyState
import de.heckenmann.danny.ui.components.VerticalScrollViewport
import de.heckenmann.danny.ui.modal.ComposeModalRequester

/** Renders the filtered folder contents and delegates each row action to the browser panel. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun WorkspaceFileResults(
    listing: WorkspaceBrowserListing,
    visibleFiles: List<WorkspaceFile>,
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
        )
    val sources = workspaceResultSources(shownDirectories, rows)
    val actionable = sources.keys.toList()
    val visibleKeys = (actionable + rows.map { "file:${it.path}" }).toSet()
    key(currentDirectory) {
        val selectionState = remember { mutableStateOf(WorkspaceBrowserSelection()) }
        var selection by selectionState
        LaunchedEffect(visibleKeys) { selection = selection.retainVisible(visibleKeys) }

        fun selectedSources() = sources.filterKeys { it in selection.keys }.values.toList()
        val selectionModifier = modifier.workspaceResultShortcuts(selectionState, actionable, currentDirectory, commands, ::selectedSources)
        WorkspaceResultViewport(selectionModifier, { WorkspaceBatchToolbar(selectedSources(), currentDirectory, commands) }) {
            workspacePendingResults(
                pendingImports,
                currentDirectory,
                shownDirectories,
                rows,
                crossFolderSearch,
                listing,
                onCancelImport,
                onDismissImport,
            )
            workspaceDirectoryResults(
                shownDirectories,
                downloadsByDirectory,
                selectionState,
                sources,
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
                commands,
                crossFolderSearch,
                internalDrag,
            )
        }
    }
}

@Composable
private fun WorkspaceResultViewport(
    modifier: Modifier,
    toolbar: @Composable () -> Unit,
    rows: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    Column(modifier) {
        toolbar()
        VerticalScrollViewport(rememberScrollbarAdapter(state), "Workspace files scrollbar", Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("workspace-file-results"), state = state, content = rows)
        }
    }
}

private fun LazyListScope.workspaceFileRows(
    rows: List<WorkspaceTransferRow>,
    downloads: WorkspaceDownloadControls,
    actions: WorkspaceResultFileActions,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    sources: Map<String, WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    showRelativePath: Boolean,
    internalDrag: WorkspaceInternalDrag?,
) {
    items(rows, key = { "file:${it.path}" }) { entry ->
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
                    sources.filterKeys { it in selection.value.keys }.values.toList()
                } else {
                    listOf(WorkspaceMutationSource.File(file.id))
                }
            WorkspaceResultFileRow(
                file,
                actions,
                targets,
                commands,
                selection,
                sources.keys.toList(),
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
    onCancel: () -> Unit,
    onDismiss: (Int) -> Unit,
) {
    val visible = pending.filter { it.directory == directory }
    items(visible, key = { "import:${it.index}" }) { WorkspacePendingImportRow(it, onCancel) { onDismiss(it.index) } }
    workspaceEmptyResultIfNeeded(directories, rows, crossFolderSearch, listing, visible.isNotEmpty())
}

@Composable
private fun WorkspaceResultTransferRow(
    download: WorkspaceDownload,
    controls: WorkspaceDownloadControls,
    files: WorkspaceFilePort,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    showRelativePath: Boolean,
) {
    val rowKey = workspaceFileSelectionKey(download.relativePath)
    WorkspaceResultDownloadRow(
        download = download,
        controls = controls,
        files = files,
        selected = rowKey in selection.value.keys,
        showRelativePath = showRelativePath,
        onSelect = { selection.value = WorkspaceBrowserSelection(setOf(rowKey), rowKey) },
    )
}

private fun LazyListScope.workspaceEmptyResultIfNeeded(
    directories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
    crossFolderSearch: Boolean,
    listing: WorkspaceBrowserListing,
    hasPendingImports: Boolean,
) {
    if (directories.isEmpty() && rows.isEmpty() && !hasPendingImports) workspaceEmptyResult(!crossFolderSearch && listing.files.isEmpty())
}

private fun workspaceResultSources(
    directories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
): Map<String, WorkspaceMutationSource> =
    buildMap {
        directories.forEach { put("directory:${it.relativePath}", WorkspaceMutationSource.Directory(it.relativePath)) }
        rows.forEach { entry ->
            entry.file?.takeIf { entry.download == null }?.let {
                put(
                    workspaceFileSelectionKey(entry.path),
                    WorkspaceMutationSource.File(it.id),
                )
            }
        }
    }

private fun Modifier.workspaceResultShortcuts(
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    actionable: List<String>,
    directory: String,
    commands: WorkspaceBatchCommands,
    selectedSources: () -> List<WorkspaceMutationSource>,
): Modifier =
    workspaceSelectionShortcuts(
        copy = { commands.capture(selectedSources(), false) },
        cut = { commands.capture(selectedSources(), true) },
        paste = { commands.paste(directory) },
        delete = { commands.delete(selectedSources()) },
        rename = {
            val directory = selectedSources().singleOrNull() as? WorkspaceMutationSource.Directory
            directory != null && commands.renameDirectory(directory)
        },
        selectAll = {
            if (actionable.isEmpty()) {
                false
            } else {
                selection.value = WorkspaceBrowserSelection.all(actionable)
                true
            }
        },
        clear = {
            if (selection.value.keys.isEmpty()) {
                false
            } else {
                selection.value = WorkspaceBrowserSelection()
                true
            }
        },
    )

@Composable
private fun WorkspaceResultDownloadRow(
    download: WorkspaceDownload,
    controls: WorkspaceDownloadControls,
    files: WorkspaceFilePort,
    selected: Boolean,
    showRelativePath: Boolean,
    onSelect: () -> Unit,
) {
    WorkspaceDownloadRow(
        download = download,
        controlsEnabled = controls.isEnabled(download.id),
        onPause = { controls.run(download.id, "pause") { files.pauseDownload(download.id) } },
        onResume = { controls.run(download.id, "resume") { files.resumeDownload(download.id) } },
        onCancel = { controls.run(download.id, "cancel") { files.cancelDownload(download.id) } },
        selected = selected,
        showRelativePath = showRelativePath,
        onSelect = onSelect,
    )
}

private fun LazyListScope.workspaceEmptyResult(emptyFolder: Boolean) {
    item(key = "empty") {
        PanelEmptyState(
            title = if (emptyFolder) "This folder is empty" else "No matching files",
            body = "Import a file, sync the workspace directory, or change the current filter.",
        )
    }
}

internal fun workspaceFileSelectionKey(path: String): String = "file:${path.replace('\\', '/')}"
