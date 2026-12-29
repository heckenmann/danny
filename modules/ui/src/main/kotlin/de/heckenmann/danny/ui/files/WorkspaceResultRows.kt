/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.DefaultContextMenuRepresentation
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mobilebytelabs.kmptoolkit.clipboard.copyToClipboard
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.ui.modal.ComposeModalRequester

internal class WorkspaceResultFileActions(
    val files: WorkspaceFilePort,
    val modal: ComposeModalRequester,
    val refresh: () -> Unit,
    val status: (String) -> Unit,
    val openCanvas: (WorkspaceFile) -> Unit,
    val importSvg: (WorkspaceFile) -> Unit,
    val saveAs: ((WorkspaceFile) -> Unit)?,
    val openWith: ((WorkspaceFile) -> Unit)?,
    val previewPdf: ((WorkspaceFile) -> Unit)?,
    val previewImage: ((WorkspaceFile) -> Unit)?,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WorkspaceResultFileRow(
    file: WorkspaceFile,
    actions: WorkspaceResultFileActions,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    actionable: List<String>,
    showRelativePath: Boolean,
    dragSource: Modifier,
) {
    val editorAvailable = rememberEditorAvailability(file, actions.files)
    val rowKey = workspaceFileSelectionKey(file.relativePath)
    WorkspaceContextMenu(items = {
        workspaceFileContextItems(file, actions, targets, commands, editorAvailable) {
            requestWorkspaceRename(
                file,
                file.relativePath.substringAfterLast('/'),
                actions.files,
                actions.modal,
                actions.refresh,
                actions.status,
            )
        }
    }) {
        WorkspaceFileRow(
            file = file,
            editorAvailable = editorAvailable,
            workspaceFileService = actions.files,
            openCanvas = { actions.openCanvas(file) },
            importSvg = { actions.importSvg(file) },
            previewPdf = actions.previewPdf?.let { callback -> { callback(file) } },
            modalRequester = actions.modal,
            refresh = actions.refresh,
            setStatus = actions.status,
            saveAs = actions.saveAs?.let { callback -> { callback(file) } },
            openWith = actions.openWith?.let { callback -> { callback(file) } },
            previewImage = actions.previewImage?.takeIf { file.isPreviewableRasterImage() }?.let { callback -> { callback(file) } },
            selected = rowKey in selection.value.keys,
            showRelativePath = showRelativePath,
            onSelect = { gesture -> selection.value = selection.value.select(rowKey, actionable, gesture) },
            singleSelection = selection.value.keys.size == 1,
            dragSource = dragSource,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun workspaceFileContextItems(
    file: WorkspaceFile,
    actions: WorkspaceResultFileActions,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    editorAvailable: Boolean,
    rename: () -> Unit,
): List<ContextMenuItem> =
    buildList {
        if (targets.size == 1) {
            if (file.mimeType == CANVAS_MIME_TYPE) add(ContextMenuItem("Open canvas") { actions.openCanvas(file) })
            if (file.isSvg()) {
                add(ContextMenuItem("Import SVG into canvas") { actions.importSvg(file) })
            }
            if (file.isPreviewablePdf()) {
                actions.previewPdf?.let { preview -> add(ContextMenuItem("Preview PDF") { preview(file) }) }
            }
            if (file.isPreviewableRasterImage()) {
                actions.previewImage?.let { preview -> add(ContextMenuItem("Preview image") { preview(file) }) }
            }
            if (editorAvailable) {
                add(
                    ContextMenuItem("Open in text editor") {
                        requestWorkspaceTextEditor(file, actions.files, actions.modal, actions.refresh, actions.status)
                    },
                )
            }
            actions.openWith?.let { open -> add(ContextMenuItem("Open with…") { open(file) }) }
            actions.saveAs?.let { save -> add(ContextMenuItem("Save as…") { save(file) }) }
            add(
                ContextMenuItem("Properties") {
                    actions.modal.request(workspaceFileProperties(file, file.relativePath.substringAfterLast('/')))
                },
            )
            add(
                ContextMenuItem("Copy metadata") {
                    copyToClipboard(file.toClipboardMetadata())
                    actions.status("Copied metadata for ${file.relativePath}")
                },
            )
        }
        addWorkspaceMutationItems(file, targets, commands, rename)
    }

@OptIn(ExperimentalFoundationApi::class)
private fun MutableList<ContextMenuItem>.addWorkspaceMutationItems(
    file: WorkspaceFile,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    rename: () -> Unit,
) {
    if (commands.enabled) {
        add(ContextMenuItem("Copy") { if (!commands.capture(targets, false)) return@ContextMenuItem })
        add(ContextMenuItem("Cut") { if (!commands.capture(targets, true)) return@ContextMenuItem })
        if (targets.size == 1) {
            add(ContextMenuItem("Rename", rename))
            add(
                ContextMenuItem("Duplicate") {
                    if (!commands.duplicate(WorkspaceMutationSource.File(file.id), file.relativePath)) return@ContextMenuItem
                },
            )
        }
        add(ContextMenuItem("Delete") { if (!commands.delete(targets)) return@ContextMenuItem })
    }
}

private fun WorkspaceFile.isSvg(): Boolean = mimeType == "image/svg+xml" || relativePath.endsWith(".svg", ignoreCase = true)

internal fun WorkspaceFile.isPreviewablePdf(): Boolean =
    (mimeType == "application/pdf" && sha256 != null) ||
        (
            sha256 == null &&
                mimeType == "application/octet-stream" &&
                relativePath.endsWith(
                    ".pdf",
                    true,
                ) &&
                sizeBytes in 1..32L * 1024 * 1024
        )

@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.workspaceDirectoryResults(
    directories: List<WorkspaceDirectoryEntry>,
    downloads: Map<String, List<WorkspaceDownload>>,
    selection: androidx.compose.runtime.MutableState<WorkspaceBrowserSelection>,
    sources: Map<String, WorkspaceMutationSource>,
    orderedKeys: List<String>,
    roots: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    onOpen: (String) -> Unit,
    canDropFiles: Boolean,
    onDropFiles: (String, List<java.io.File>) -> Unit,
    internalDrag: WorkspaceInternalDrag?,
) {
    items(directories, key = { "directory:${it.relativePath}" }) { directory ->
        val rowKey = "directory:${directory.relativePath}"
        val source = WorkspaceMutationSource.Directory(directory.relativePath)
        val targets =
            if (rowKey in
                selection.value.keys
            ) {
                roots
            } else {
                listOf(source)
            }
        WorkspaceContextMenu(items = { workspaceDirectoryContextItems(source, targets, commands) { onOpen(directory.relativePath) } }) {
            Box(
                Modifier
                    .workspaceInternalDragRegion(internalDrag, directory.relativePath) { workspaceDragEntries(sources, targets) }
                    .workspaceExternalDrop(canDropFiles) { onDropFiles(directory.relativePath, it) },
            ) {
                WorkspaceDirectoryRow(
                    directory = directory,
                    activeDownloads = downloads[directory.relativePath].orEmpty().size,
                    onOpen = { onOpen(directory.relativePath) },
                    selected = rowKey in selection.value.keys,
                    onSelect = { gesture -> selection.value = selection.value.select(rowKey, orderedKeys, gesture) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceContextMenu(
    items: () -> List<ContextMenuItem>,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val representation =
        remember(colors.surfaceContainerHigh, colors.onSurface, colors.surfaceContainerHighest) {
            DefaultContextMenuRepresentation(colors.surfaceContainerHigh, colors.onSurface, colors.surfaceContainerHighest)
        }
    CompositionLocalProvider(LocalContextMenuRepresentation provides representation) {
        ContextMenuArea(items = items, content = content)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun workspaceDirectoryContextItems(
    source: WorkspaceMutationSource.Directory,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    onOpen: () -> Unit,
): List<ContextMenuItem> =
    buildList {
        add(ContextMenuItem("Open") { onOpen() })
        if (commands.enabled) {
            add(
                ContextMenuItem("Copy") {
                    if (!commands.capture(targets, false)) return@ContextMenuItem
                },
            )
            add(
                ContextMenuItem("Cut") {
                    if (!commands.capture(targets, true)) return@ContextMenuItem
                },
            )
            if (targets.size == 1) {
                add(
                    ContextMenuItem("Rename") {
                        if (!commands.renameDirectory(source)) return@ContextMenuItem
                    },
                )
                add(
                    ContextMenuItem("Duplicate") {
                        if (!commands.duplicate(source, source.relativePath)) return@ContextMenuItem
                    },
                )
            }
            add(
                ContextMenuItem("Delete") {
                    if (!commands.delete(targets)) return@ContextMenuItem
                },
            )
        }
    }
