/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import de.heckenmann.danny.protocol.workspaceTextEditorFormat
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
    onSelect: () -> Unit = {},
    previewPdf: (() -> Unit)? = null,
) {
    val name = workspaceFileRowDisplayName(file.relativePath, showRelativePath)
    val fileName = workspaceFileRowBaseName(file.relativePath)
    val canOpen = !locked && file.mimeType == CANVAS_MIME_TYPE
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
                        .semantics { this.selected = selected }
                        .onPreviewKeyEvent { event ->
                            if (selected && !locked && event.dispatchWorkspaceMutation(rename, delete)) {
                                true
                            } else if (canOpen && event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                                openCanvas()
                                true
                            } else {
                                false
                            }
                        }.combinedClickable(onClick = onSelect, onDoubleClick = if (canOpen) openCanvas else null)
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
                        formatWorkspaceFileTimestamp(file.updatedAt),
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
            )
        }
    }
}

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
                FileMenuItem("Open canvas document", enabled = !locked) { perform(openCanvas) }
            }
            if (file.mimeType == "image/svg+xml" || name.endsWith(".svg", ignoreCase = true)) {
                FileMenuItem("Import SVG into canvas", enabled = !locked) { perform(importSvg) }
            }
            if (previewPdf != null && file.mimeType == "application/pdf" && file.sha256 != null) {
                FileMenuItem("Preview PDF", enabled = !locked) { perform(previewPdf) }
            }
            saveAs?.let { save ->
                FileMenuItem("Save workspace file as", enabled = !locked) { perform(save) }
            }
            openWith?.let { choose ->
                FileMenuItem("Open with…", enabled = !locked) { perform(choose) }
            }
            FileMenuItem("File properties") {
                perform { modalRequester.request(workspaceFileProperties(file, name)) }
            }
            FileMenuItem("Copy file metadata") {
                perform {
                    copyToClipboard(file.toClipboardMetadata())
                    setStatus("Copied metadata for ${file.relativePath}")
                }
            }
            if (workspaceTextEditorFormat(file.relativePath, file.mimeType) != null) {
                FileMenuItem("Open in text editor", enabled = !locked) {
                    perform { requestWorkspaceTextEditor(file, workspaceFileService, modalRequester, refresh, setStatus) }
                }
            }
            FileMenuItem("Rename workspace file", enabled = !locked) { perform(rename) }
            FileMenuItem("Delete workspace file", enabled = !locked) { perform(delete) }
        }
    }
}

private fun requestWorkspaceTextEditor(
    file: WorkspaceFile,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
) {
    modalRequester.request(
        workspaceTextEditorModal(file, workspaceFileService) { saved ->
            setStatus("Saved ${saved.relativePath}")
            refresh()
        },
    )
}

private fun requestWorkspaceRename(
    file: WorkspaceFile,
    name: String,
    workspaceFileService: WorkspaceFilePort,
    modalRequester: ComposeModalRequester,
    refresh: () -> Unit,
    setStatus: (String) -> Unit,
) {
    modalRequester.request(
        ComposeContentModal(title = "Rename file") { dismiss ->
            RenameFileDialog(
                currentName = name,
                onCancel = dismiss,
                onRename = { newName ->
                    runCatching { workspaceFileService.renameFile(file.id, newName) }
                        .onSuccess {
                            setStatus("Renamed to ${it.relativePath}")
                            refresh()
                            dismiss()
                        }.onFailure { setStatus(it.toUiErrorMessage()) }
                },
            )
        },
    )
}

@Composable
private fun FileMenuItem(
    title: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(text = { Text(title) }, enabled = enabled, onClick = onClick)
}

/** Formats the complete file metadata used by the copy action. */
internal fun WorkspaceFile.toClipboardMetadata(): String =
    buildString {
        appendLine("path=$relativePath")
        appendLine("mimeType=${if (sha256 == null) "not checked" else mimeType}")
        appendLine("sizeBytes=$sizeBytes")
        appendLine("sha256=${sha256 ?: "not calculated"}")
    }.trimEnd()

@Composable
private fun RenameFileDialog(
    currentName: String,
    onCancel: () -> Unit,
    onRename: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    ModalDialogLayout(
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("File name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalPrimaryButton(
                label = "Rename",
                enabled = name.isNotBlank(),
                onClick = { onRename(name.trim()) },
            )
        },
    )
}
