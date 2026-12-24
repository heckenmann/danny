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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import de.heckenmann.danny.ui.components.ActionIconButton
import de.heckenmann.danny.ui.components.HorizontalScrollViewport
import de.heckenmann.danny.ui.components.PanelDropdownField
import de.heckenmann.danny.ui.components.PanelSelectOption
import java.text.NumberFormat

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
    selected: Boolean = false,
    onSelect: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val total = download.totalBytes?.takeIf { it > 0 }
    val paused = download.state == WorkspaceDownloadState.PAUSED
    val state = if (paused) "Paused" else "Downloading"
    val rate = rememberWorkspaceDownloadRate(download)
    BoxWithConstraints(Modifier.fillMaxWidth().background(if (selected) colors.secondaryContainer else colors.surface)) {
        val showRate = maxWidth >= 420.dp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .semantics {
                            this.selected = selected
                            stateDescription = state
                        }.combinedClickable(onClick = onSelect)
                        .padding(start = 8.dp, top = 4.dp, bottom = 5.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    download.relativePath.replace('\\', '/').substringAfterLast('/'),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                DownloadMetrics(download.downloadedBytes, total, rate.takeIf { showRate })
            }
            IconButton(onClick = if (paused) onResume else onPause, enabled = controlsEnabled) {
                val icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause
                Icon(icon, contentDescription = if (paused) "Resume download" else "Pause download")
            }
            IconButton(onClick = onCancel, enabled = controlsEnabled) {
                Icon(Icons.Filled.Close, contentDescription = "Cancel download")
            }
        }
        val indicator = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        when {
            total != null ->
                LinearProgressIndicator(
                    progress = { (download.downloadedBytes.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                    modifier = indicator,
                )
            !paused -> LinearProgressIndicator(modifier = indicator)
        }
    }
}

@Composable
private fun DownloadMetric(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun DownloadMetrics(
    downloadedBytes: Long,
    total: Long?,
    rate: Long?,
) {
    val completed = formatWorkspaceFileSize(downloadedBytes)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DownloadMetric(if (total == null) completed else "$completed / ${formatWorkspaceFileSize(total)}")
        if (total != null) {
            val fraction = (downloadedBytes.toDouble() / total).coerceIn(0.0, 1.0)
            DownloadMetric(NumberFormat.getPercentInstance().format(fraction))
        }
        if (rate != null) {
            DownloadMetric("${formatWorkspaceFileSize(rate)}/s")
            val remaining = total?.minus(downloadedBytes)?.takeIf { it > 0 }
            if (remaining != null) DownloadMetric(formatWorkspaceDownloadEta(remaining, rate))
        }
    }
}
