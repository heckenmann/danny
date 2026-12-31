/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.components.PanelEmptyState
import de.heckenmann.danny.ui.components.VerticalScrollViewport
import androidx.compose.material3.MaterialTheme as Material3Theme

/** Summarizes the managed and transferred bytes represented by the result list. */
internal data class WorkspaceResultByteCounts(
    /** Bytes in the current selection. */
    val selected: Long,
    /** Bytes across the currently visible file and transfer rows. */
    val visible: Long,
)

/** Indexed once per listing. Selection roots already exclude descendants of selected folders. */
internal fun workspaceSourceSizes(files: List<WorkspaceFile>): Map<WorkspaceMutationSource, Long> =
    buildMap {
        for (file in files) {
            put(WorkspaceMutationSource.File(file.id), file.sizeBytes)
            val path = file.relativePath.replace('\\', '/')
            var slash = path.indexOf('/')
            while (slash >= 0) {
                val folder = WorkspaceMutationSource.Directory(path.substring(0, slash))
                put(folder, (get(folder) ?: 0L) + file.sizeBytes)
                slash = path.indexOf('/', slash + 1)
            }
        }
    }

@Composable
internal fun WorkspaceResultSummary(
    itemCount: Int,
    selectedCount: Int,
    selectedBytes: Long,
    visibleBytes: Long,
    activeDownloadCount: Int,
    failedDownloadCount: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val itemLabel = if (itemCount == 1) "1 item" else "$itemCount items"
        val transfers =
            buildList {
                if (activeDownloadCount > 0) add("$activeDownloadCount active")
                if (failedDownloadCount > 0) add("$failedDownloadCount failed")
            }
        Text(
            (listOf(itemLabel) + transfers).joinToString(" · "),
            style = Material3Theme.typography.labelSmall,
            color = Material3Theme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        val size = if (selectedCount > 0) selectedBytes else visibleBytes
        val selection = if (selectedCount > 0) "$selectedCount selected · " else ""
        Text(
            "$selection${formatWorkspaceFileSize(size)}",
            style = Material3Theme.typography.labelSmall,
            color = Material3Theme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
internal fun WorkspaceResultViewport(
    modifier: Modifier,
    toolbar: @Composable () -> Unit,
    summary: @Composable () -> Unit,
    rows: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    Column(modifier) {
        toolbar()
        VerticalScrollViewport(rememberScrollbarAdapter(state), "Workspace files scrollbar", Modifier.weight(1f)) {
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxSize().testTag("workspace-file-results"),
                state = state,
                content = rows,
            )
        }
        summary()
    }
}

@Composable
internal fun WorkspaceLoadingRow(index: Int) {
    val placeholder = Material3Theme.colorScheme.surfaceVariant
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("workspace-loading-row-$index")
                .semantics { stateDescription = "Loading workspace item" }
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(24.dp).background(placeholder, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.fillMaxWidth(0.75f).height(9.dp).background(placeholder, RoundedCornerShape(5.dp)))
            Box(Modifier.fillMaxWidth(0.4f).height(7.dp).background(placeholder, RoundedCornerShape(4.dp)))
        }
    }
}

@Composable
internal fun WorkspaceResultTransferRow(
    download: WorkspaceDownload,
    controls: WorkspaceDownloadControls,
    files: WorkspaceFilePort,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    showRelativePath: Boolean,
) {
    val rowKey = "download:${download.id}"
    WorkspaceDownloadRow(
        download = download,
        controlsEnabled = controls.isEnabled(download.id),
        onPause = { controls.run(download.id, "pause") { files.pauseDownload(download.id) } },
        onResume = { controls.run(download.id, "resume") { files.resumeDownload(download.id) } },
        onRetry = { controls.run(download.id, "retry") { files.retryDownload(download.id) } },
        onCancel = { controls.run(download.id, "cancel") { files.cancelDownload(download.id) } },
        selected = rowKey in selection.value.keys,
        showRelativePath = showRelativePath,
        onSelect = { selection.value = WorkspaceBrowserSelection(setOf(rowKey), rowKey) },
    )
}

internal fun LazyListScope.workspaceEmptyResultIfNeeded(
    directories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
    crossFolderSearch: Boolean,
    listing: WorkspaceBrowserListing,
    searchActive: Boolean,
    hasPendingImports: Boolean,
) {
    if (directories.isEmpty() && rows.isEmpty() && !hasPendingImports) {
        workspaceEmptyResult(!searchActive && !crossFolderSearch && listing.files.isEmpty())
    }
}

internal fun workspaceResultSources(
    directories: List<WorkspaceDirectoryEntry>,
    rows: List<WorkspaceTransferRow>,
): Map<String, WorkspaceMutationSource> =
    buildMap {
        directories.forEach { put("directory:${it.relativePath}", WorkspaceMutationSource.Directory(it.relativePath)) }
        rows.forEach { entry ->
            entry.file?.takeIf { entry.downloadId == null }?.let {
                put(workspaceFileSelectionKey(entry.path), WorkspaceMutationSource.File(it.id))
            }
        }
    }

internal fun Modifier.workspaceResultShortcuts(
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

private fun LazyListScope.workspaceEmptyResult(emptyFolder: Boolean) {
    item(key = "empty") {
        PanelEmptyState(
            title = if (emptyFolder) "This folder is empty" else "No matching files",
            body = "Import a file, sync the workspace directory, or change the current filter.",
        )
    }
}

private fun hasSelectedParent(
    path: String,
    folders: Set<String>,
): Boolean {
    if (folders.isEmpty()) return false
    val normalized = path.replace('\\', '/')
    var slash = normalized.indexOf('/')
    while (slash >= 0) {
        if (normalized.substring(0, slash) in folders) return true
        slash = normalized.indexOf('/', slash + 1)
    }
    return false
}

internal fun workspaceSelectionRoots(
    sources: Map<String, WorkspaceMutationSource>,
    keys: Set<String>,
): List<WorkspaceMutationSource> {
    val folders = keys.mapNotNullTo(hashSetOf()) { (sources[it] as? WorkspaceMutationSource.Directory)?.relativePath }
    return sources.mapNotNull { (key, source) -> source.takeIf { key in keys && !hasSelectedParent(key.substringAfter(':'), folders) } }
}

@Composable
internal fun rememberResultCounts(
    selectedKeys: Set<String>,
    roots: List<WorkspaceMutationSource>,
    allFiles: List<WorkspaceFile>,
    rows: List<WorkspaceTransferRow>,
    byId: Map<String, WorkspaceDownload>,
): WorkspaceResultByteCounts {
    val sizes = remember(allFiles) { lazy { workspaceSourceSizes(allFiles) } }
    val managedBytes by androidx.compose.runtime.produceState(0L, sizes, roots) {
        value =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                roots.sumOf { sizes.value[it] ?: 0L }
            }
    }
    val visibleFileBytes by androidx.compose.runtime.produceState(0L, rows) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { rows.sumOf { it.file?.sizeBytes ?: 0L } }
    }
    val transfers = remember(rows) { rows.filter { it.downloadId != null } }
    var selected = managedBytes
    var visible = visibleFileBytes
    for (row in transfers) {
        val bytes = byId.getValue(checkNotNull(row.downloadId)).downloadedBytes
        if (row.key in selectedKeys) selected += bytes
        if (row.file == null) visible += bytes
    }
    return WorkspaceResultByteCounts(selected, visible)
}

/** Summarizes the managed and transferred bytes represented by the result list. */
@Composable
internal fun WorkspaceTransferSummary(
    itemCount: Int,
    selectedCount: Int,
    byteCounts: WorkspaceResultByteCounts,
    downloads: List<WorkspaceDownload>,
) {
    val failed = downloads.count { it.state == WorkspaceDownloadState.FAILED }
    WorkspaceResultSummary(
        itemCount = itemCount,
        selectedCount = selectedCount,
        selectedBytes = byteCounts.selected,
        visibleBytes = byteCounts.visible,
        activeDownloadCount = downloads.size - failed,
        failedDownloadCount = failed,
    )
}
