/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
): List<FileContextAction> =
    buildList {
        if (targets.size == 1) {
            if (file.mimeType == CANVAS_MIME_TYPE) add(FileContextAction("Open canvas", Icons.Filled.Brush) { actions.openCanvas(file) })
            if (file.isSvg()) {
                add(FileContextAction("Import SVG into canvas", Icons.Filled.AddPhotoAlternate) { actions.importSvg(file) })
            }
            if (file.isPreviewablePdf()) {
                actions.previewPdf?.let { preview -> add(FileContextAction("Preview PDF", Icons.Filled.PictureAsPdf) { preview(file) }) }
            }
            if (file.isPreviewableRasterImage()) {
                actions.previewImage?.let { preview -> add(FileContextAction("Preview image", Icons.Filled.Image) { preview(file) }) }
            }
            if (editorAvailable) {
                add(
                    FileContextAction("Open in text editor", Icons.Filled.Edit) {
                        requestWorkspaceTextEditor(file, actions.files, actions.modal, actions.refresh, actions.status)
                    },
                )
            }
            actions.openWith?.let { open -> add(FileContextAction("Open with…", Icons.AutoMirrored.Filled.OpenInNew) { open(file) }) }
            actions.saveAs?.let { save -> add(FileContextAction("Save as…", Icons.Filled.Save) { save(file) }) }
            add(
                FileContextAction("Properties", Icons.Filled.Info) {
                    actions.modal.request(workspaceFileProperties(file, file.relativePath.substringAfterLast('/')))
                },
            )
            add(
                FileContextAction("Copy metadata", Icons.Filled.ContentCopy) {
                    copyToClipboard(file.toClipboardMetadata())
                    actions.status("Copied metadata for ${file.relativePath}")
                },
            )
        }
        addWorkspaceMutationItems(file, targets, commands, rename)
    }

@OptIn(ExperimentalFoundationApi::class)
private fun MutableList<FileContextAction>.addWorkspaceMutationItems(
    file: WorkspaceFile,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    rename: () -> Unit,
) {
    if (commands.enabled) {
        add(FileContextAction("Copy", Icons.Filled.ContentCopy) { if (!commands.capture(targets, false)) return@FileContextAction })
        add(FileContextAction("Cut", Icons.Filled.ContentCut) { if (!commands.capture(targets, true)) return@FileContextAction })
        if (targets.size == 1) {
            add(FileContextAction("Rename", Icons.Filled.DriveFileRenameOutline, rename))
            add(
                FileContextAction("Duplicate", Icons.Filled.FileCopy) {
                    if (!commands.duplicate(WorkspaceMutationSource.File(file.id), file.relativePath)) return@FileContextAction
                },
            )
        }
        add(FileContextAction("Delete", Icons.Filled.DeleteOutline) { if (!commands.delete(targets)) return@FileContextAction })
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
private fun workspaceDirectoryContextItems(
    source: WorkspaceMutationSource.Directory,
    targets: List<WorkspaceMutationSource>,
    commands: WorkspaceBatchCommands,
    onOpen: () -> Unit,
): List<FileContextAction> =
    buildList {
        add(FileContextAction("Open", Icons.Filled.FolderOpen) { onOpen() })
        if (commands.enabled) {
            add(
                FileContextAction("Copy", Icons.Filled.ContentCopy) {
                    if (!commands.capture(targets, false)) return@FileContextAction
                },
            )
            add(
                FileContextAction("Cut", Icons.Filled.ContentCut) {
                    if (!commands.capture(targets, true)) return@FileContextAction
                },
            )
            if (targets.size == 1) {
                add(
                    FileContextAction("Rename", Icons.Filled.DriveFileRenameOutline) {
                        if (!commands.renameDirectory(source)) return@FileContextAction
                    },
                )
                add(
                    FileContextAction("Duplicate", Icons.Filled.FileCopy) {
                        if (!commands.duplicate(source, source.relativePath)) return@FileContextAction
                    },
                )
            }
            add(
                FileContextAction("Delete", Icons.Filled.DeleteOutline) {
                    if (!commands.delete(targets)) return@FileContextAction
                },
            )
        }
    }
