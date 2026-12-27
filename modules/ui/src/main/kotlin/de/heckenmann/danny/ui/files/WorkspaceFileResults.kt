/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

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
) {
    val downloadsByDirectory = downloads.groupBy { it.relativePath.replace('\\', '/').substringBeforeLast('/', "") }
    val currentDownloads = if (crossFolderSearch) downloads else downloadsByDirectory[currentDirectory].orEmpty()
    val shownDirectories = if (crossFolderSearch) emptyList() else listing.directories
    val rows = remember(visibleFiles, currentDownloads, sort) { workspaceTransferRows(visibleFiles, currentDownloads, sort) }
    val commands = rememberWorkspaceBatchCommands(workspaceFileService, modalRequester, refresh, setStatus)
    val sources =
        buildMap {
            shownDirectories.forEach { put("directory:${it.relativePath}", WorkspaceMutationSource.Directory(it.relativePath)) }
            rows.forEach { entry ->
                entry.file?.takeIf { entry.download == null }?.let { put("file:${it.id}", WorkspaceMutationSource.File(it.id)) }
            }
        }
    val actionable = sources.keys.toList()
    val visibleKeys = (actionable + currentDownloads.map { "transfer:${it.id}" }).toSet()
    key(currentDirectory) {
        val state = rememberLazyListState()
        var selection by remember { mutableStateOf(WorkspaceBrowserSelection()) }
        LaunchedEffect(visibleKeys) { selection = selection.retainVisible(visibleKeys) }

        fun selectedSources() = sources.filterKeys { it in selection.keys }.values.toList()
        val selectionModifier =
            modifier.workspaceSelectionShortcuts(
                copy = { commands.capture(selectedSources(), false) },
                cut = { commands.capture(selectedSources(), true) },
                paste = { commands.paste(currentDirectory) },
                delete = { commands.delete(selectedSources()) },
                selectAll = {
                    if (actionable.isEmpty()) {
                        false
                    } else {
                        selection = WorkspaceBrowserSelection.all(actionable)
                        true
                    }
                },
                clear = {
                    if (selection.keys.isEmpty()) {
                        false
                    } else {
                        selection = WorkspaceBrowserSelection()
                        true
                    }
                },
            )
        Column(selectionModifier) {
            WorkspaceBatchToolbar(selectedSources(), currentDirectory, commands)
            VerticalScrollViewport(rememberScrollbarAdapter(state), "Workspace files scrollbar", Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().testTag("workspace-file-results"), state = state) {
                    if (shownDirectories.isEmpty() && rows.isEmpty()) {
                        workspaceEmptyResult(!crossFolderSearch && listing.files.isEmpty())
                    }
                    items(shownDirectories, key = { "directory:${it.relativePath}" }) { directory ->
                        val rowKey = "directory:${directory.relativePath}"
                        WorkspaceDirectoryRow(
                            directory = directory,
                            activeDownloads = downloadsByDirectory[directory.relativePath].orEmpty().size,
                            onOpen = { onOpenDirectory(directory.relativePath) },
                            selected = rowKey in selection.keys,
                            onSelect = { gesture -> selection = selection.select(rowKey, actionable, gesture) },
                        )
                    }
                    items(rows, key = { "file:${it.path}" }) { entry ->
                        val download = entry.download
                        val file = entry.file
                        if (download != null) {
                            val rowKey = "transfer:${download.id}"
                            WorkspaceDownloadRow(
                                download = download,
                                controlsEnabled = downloadControls.isEnabled(download.id),
                                onPause = {
                                    downloadControls.run(
                                        download.id,
                                        "pause",
                                    ) { workspaceFileService.pauseDownload(download.id) }
                                },
                                onResume = {
                                    downloadControls.run(
                                        download.id,
                                        "resume",
                                    ) { workspaceFileService.resumeDownload(download.id) }
                                },
                                onCancel = {
                                    downloadControls.run(
                                        download.id,
                                        "cancel",
                                    ) { workspaceFileService.cancelDownload(download.id) }
                                },
                                selected = rowKey in selection.keys,
                                showRelativePath = crossFolderSearch,
                                onSelect = { selection = WorkspaceBrowserSelection(setOf(rowKey), rowKey) },
                            )
                        } else if (file != null) {
                            val rowKey = "file:${file.id}"
                            WorkspaceFileRow(
                                file = file,
                                workspaceFileService = workspaceFileService,
                                openCanvas = { onOpenCanvas(file) },
                                importSvg = { onImportSvg(file) },
                                previewPdf = onPreviewPdf?.let { callback -> { callback(file) } },
                                modalRequester = modalRequester,
                                refresh = refresh,
                                setStatus = setStatus,
                                saveAs = onSaveAs?.let { callback -> { callback(file) } },
                                openWith = onOpenWith?.let { callback -> { callback(file) } },
                                selected = rowKey in selection.keys,
                                showRelativePath = crossFolderSearch,
                                onSelect = { gesture -> selection = selection.select(rowKey, actionable, gesture) },
                                singleSelection = selection.keys.size == 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.workspaceEmptyResult(emptyFolder: Boolean) {
    item(key = "empty") {
        PanelEmptyState(
            title = if (emptyFolder) "This folder is empty" else "No matching files",
            body = "Import a file, sync the workspace directory, or change the current filter.",
        )
    }
}
