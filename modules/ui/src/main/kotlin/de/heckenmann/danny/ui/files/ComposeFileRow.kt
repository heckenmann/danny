/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mobilebytelabs.kmptoolkit.clipboard.copyToClipboard
import de.heckenmann.danny.protocol.CANVAS_MIME_TYPE
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*

/**
 * Renders a single workspace file row with rename, copy, open-canvas, and delete actions.
 */
@Composable
internal fun WorkspaceFileRow(
    file: WorkspaceFile,
    workspaceFileService: WorkspaceFilePort,
    openCanvas: () -> Unit,
    importSvg: () -> Unit,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
    locked: Boolean = false,
    saveAs: (() -> Unit)? = null,
    openWith: (() -> Unit)? = null,
    selected: Boolean = false,
    showRelativePath: Boolean = false,
    onSelect: (WorkspaceSelectionGesture) -> Unit = {},
    singleSelection: Boolean = true,
    previewPdf: (() -> Unit)? = null,
    previewImage: (() -> Unit)? = null,
    dragSource: Modifier = Modifier,
    editorAvailable: Boolean = rememberEditorAvailability(file, workspaceFileService),
) {
    val name = workspaceFileRowDisplayName(file.relativePath, showRelativePath)
    val fileName = workspaceFileRowBaseName(file.relativePath)
    val canOpen = !locked && file.mimeType == CANVAS_MIME_TYPE
    val activate: (() -> Unit)? =
        when {
            locked -> null
            canOpen -> openCanvas
            previewImage != null -> previewImage
            file.isPreviewablePdf() -> previewPdf
            editorAvailable ->
                { -> requestWorkspaceTextEditor(file, workspaceFileService, modalRequester, refresh, setStatus) }
            else -> null
        }
    val rename = { requestWorkspaceRename(file, fileName, workspaceFileService, modalRequester, refresh, setStatus) }
    val delete = { requestWorkspaceFileDeletion(file, workspaceFileService, modalRequester, refresh, setStatus) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showType = maxWidth >= 360.dp
        val showDate = maxWidth >= 500.dp
        val colors = MaterialTheme.colorScheme
        val background = if (selected) colors.secondaryContainer else colors.surface
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).background(background),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .then(dragSource)
                        .semantics { this.selected = selected }
                        .onPreviewKeyEvent { event ->
                            workspaceFileRowKeyAction(
                                event,
                                selected && singleSelection,
                                locked,
                                canOpen,
                                activate,
                                openCanvas,
                                rename,
                                delete,
                            )
                        }.workspaceSelectionClickable(onSelect, activate)
                        .padding(start = 8.dp, end = 4.dp),
            ) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = colors.onSurfaceVariant)
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatWorkspaceFileSize(file.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
                if (showType || file.sha256 == null) {
                    Text(
                        if (file.sha256 == null) "Type and hash not checked" else file.mimeType,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 112.dp),
                    )
                }
                if (showDate) {
                    Text(
                        formatWorkspaceFileTimestamp(file.modifiedAt.orEmpty()),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 136.dp),
                    )
                }
            }
            WorkspaceFileActionsMenu(
                name,
                file,
                locked,
                workspaceFileService,
                openCanvas,
                importSvg,
                modalRequester,
                refresh,
                setStatus,
                saveAs,
                openWith,
                rename,
                delete,
                previewPdf,
                previewImage,
                editorAvailable,
            )
        }
    }
}

private fun workspaceFileRowKeyAction(
    event: androidx.compose.ui.input.key.KeyEvent,
    selectedSingle: Boolean,
    locked: Boolean,
    canOpenCanvas: Boolean,
    previewImage: (() -> Unit)?,
    openCanvas: () -> Unit,
    rename: () -> Unit,
    delete: () -> Unit,
): Boolean {
    if (selectedSingle && !locked && event.dispatchWorkspaceMutation(rename, delete)) return true
    if (selectedSingle && !locked && previewImage != null && event.isOpenKey()) {
        previewImage()
        return true
    }
    if (canOpenCanvas && event.isOpenKey()) {
        openCanvas()
        return true
    }
    return false
}

private fun androidx.compose.ui.input.key.KeyEvent.isOpenKey(): Boolean = key == Key.Enter && type == KeyEventType.KeyDown

private fun workspaceFileRowDisplayName(
    path: String,
    showRelativePath: Boolean,
): String {
    val normalizedPath = path.replace('\\', '/')
    return if (showRelativePath) normalizedPath else normalizedPath.substringAfterLast('/')
}

private fun workspaceFileRowBaseName(path: String): String = path.replace('\\', '/').substringAfterLast('/')

@Composable
private fun WorkspaceFileActionsMenu(
    name: String,
    file: WorkspaceFile,
    locked: Boolean,
    workspaceFileService: WorkspaceFilePort,
    openCanvas: () -> Unit,
    importSvg: () -> Unit,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
    saveAs: (() -> Unit)?,
    openWith: (() -> Unit)?,
    rename: () -> Unit,
    delete: () -> Unit,
    previewPdf: (() -> Unit)?,
    previewImage: (() -> Unit)?,
    editorAvailable: Boolean,
) {
    var expanded by remember(file.id) { mutableStateOf(false) }

    fun perform(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "File actions for $name")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (file.mimeType == CANVAS_MIME_TYPE) {
                FileMenuItem("Open canvas document", Icons.Filled.Brush, enabled = !locked) { perform(openCanvas) }
            }
            if (file.mimeType == "image/svg+xml" || name.endsWith(".svg", ignoreCase = true)) {
                FileMenuItem("Import SVG into canvas", Icons.Filled.AddPhotoAlternate, enabled = !locked) { perform(importSvg) }
            }
            if (previewPdf != null && file.isPreviewablePdf()) {
                FileMenuItem("Preview PDF", Icons.Filled.PictureAsPdf, enabled = !locked) { perform(previewPdf) }
            }
            if (previewImage != null) {
                FileMenuItem("Preview image", Icons.Filled.Image, enabled = !locked) { perform(previewImage) }
            }
            saveAs?.let { save ->
                FileMenuItem("Save workspace file as", Icons.Filled.Save, enabled = !locked) { perform(save) }
            }
            openWith?.let { choose ->
                FileMenuItem("Open with…", Icons.AutoMirrored.Filled.OpenInNew, enabled = !locked) { perform(choose) }
            }
            FileMenuItem("File properties", Icons.Filled.Info) {
                perform { modalRequester.request(workspaceFileProperties(file, name)) }
            }
            FileMenuItem("Copy file metadata", Icons.Filled.ContentCopy) {
                perform {
                    copyToClipboard(file.toClipboardMetadata())
                    setStatus("Copied metadata for ${file.relativePath}")
                }
            }
            if (editorAvailable) {
                FileMenuItem("Open in text editor", Icons.Filled.Edit, enabled = !locked) {
                    perform { requestWorkspaceTextEditor(file, workspaceFileService, modalRequester, refresh, setStatus) }
                }
            }
            FileMenuItem("Rename workspace file", Icons.Filled.DriveFileRenameOutline, enabled = !locked) { perform(rename) }
            FileMenuItem("Delete workspace file", Icons.Filled.DeleteOutline, enabled = !locked) { perform(delete) }
        }
    }
}

internal fun requestWorkspaceRename(
    file: WorkspaceFile,
    name: String,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
) {
    modalRequester.request(
        workspaceRenameModal("Rename file", name) { newName, dismiss ->
            runCatching { workspaceFileService.renameFile(file.id, newName) }
                .onSuccess {
                    setStatus("Renamed to ${it.relativePath}")
                    refresh()
                    dismiss()
                }.onFailure { setStatus(it.toUiErrorMessage()) }
        },
    )
}
