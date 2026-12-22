/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.ui.components.ActionIconButton
import de.heckenmann.danny.ui.components.HorizontalScrollViewport
import de.heckenmann.danny.ui.components.PanelContentCard
import de.heckenmann.danny.ui.components.PanelDropdownField
import de.heckenmann.danny.ui.components.PanelSelectOption

/** Renders clickable workspace breadcrumbs. */
@Composable
internal fun WorkspaceBreadcrumbs(
    directory: String,
    onNavigate: (String) -> Unit,
) {
    val segments = directory.trim('/').split('/').filter(String::isNotBlank)
    val scroll = rememberScrollState()
    HorizontalScrollViewport(scroll, "Workspace path scrollbar") {
        Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onNavigate("") }) { Text("Workspace") }
            var path = ""
            segments.forEach { segment ->
                path = if (path.isBlank()) segment else "$path/$segment"
                Text("/")
                val target = path
                TextButton(onClick = { onNavigate(target) }) { Text(segment) }
            }
        }
    }
}

/** Keeps both file filters usable when the browser is narrowed. */
@Composable
internal fun WorkspaceFileFilters(
    query: String,
    typeFilter: String,
    compact: Boolean,
    onQueryChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text("Search files") },
            singleLine = true,
            modifier = if (compact) Modifier.fillMaxWidth() else Modifier.weight(1f),
        )
        PanelDropdownField(
            label = "Type",
            selectedValue = typeFilter,
            options =
                listOf(
                    PanelSelectOption(ALL_FILE_TYPES, "All files"),
                    PanelSelectOption(CANVAS_FILE_TYPE, "Canvas"),
                    PanelSelectOption(OTHER_FILE_TYPE, "Other"),
                ),
            onSelected = onTypeChange,
            modifier = if (compact) Modifier.fillMaxWidth() else Modifier.weight(0.55f),
        )
    }
}

/** Renders one direct child directory. */
@Composable
internal fun WorkspaceDirectoryRow(
    directory: WorkspaceDirectoryEntry,
    activeDownloads: Int,
    onOpen: () -> Unit,
    selected: Boolean = false,
    onSelect: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val isSelected = selected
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
                    .semantics { this.selected = isSelected }
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                            onOpen()
                            true
                        } else {
                            false
                        }
                    }.combinedClickable(onClick = onSelect, onDoubleClick = onOpen)
                    .padding(start = 8.dp, end = 4.dp),
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = colors.onSurfaceVariant)
            Text(
                directory.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (activeDownloads > 0) {
                Text("$activeDownloads active", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        IconButton(onClick = onOpen) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open folder ${directory.name}")
        }
    }
}

/** Renders the action that opens the platform file picker for workspace imports. */
@Composable
internal fun WorkspaceFileImportButton(onImport: () -> Unit) {
    ActionIconButton(
        icon = Icons.Filled.FolderOpen,
        description = "Import file into current folder",
        onClick = onImport,
    )
}

/** Renders a running or paused download with controls and bounded progress. */
@Composable
internal fun WorkspaceDownloadRow(
    download: WorkspaceDownload,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    controlsEnabled: Boolean = true,
) {
    PanelContentCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Downloading ${download.relativePath.substringAfterLast('/')}")
            val total = download.totalBytes
            if (total != null && total > 0) {
                LinearProgressIndicator(
                    progress = { (download.downloadedBytes.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${formatWorkspaceFileSize(download.downloadedBytes)} / ${formatWorkspaceFileSize(total)}")
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("${formatWorkspaceFileSize(download.downloadedBytes)}")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (download.state == WorkspaceDownloadState.PAUSED) {
                    ActionIconButton(
                        icon = Icons.Filled.PlayArrow,
                        description = "Resume download",
                        onClick = onResume,
                        enabled = controlsEnabled,
                    )
                } else {
                    ActionIconButton(
                        icon = Icons.Filled.Pause,
                        description = "Pause download",
                        onClick = onPause,
                        enabled = controlsEnabled,
                    )
                }
                ActionIconButton(icon = Icons.Filled.Close, description = "Cancel download", onClick = onCancel, enabled = controlsEnabled)
            }
        }
    }
}
