/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceDownloadState
import java.text.NumberFormat

/** Renders a running or paused download with controls and bounded progress. */
@Composable
internal fun WorkspaceDownloadRow(
    download: WorkspaceDownload,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    controlsEnabled: Boolean = true,
    selected: Boolean = false,
    showRelativePath: Boolean = false,
    onSelect: () -> Unit = {},
) {
    val state = download.state.workspaceDownloadLabel()
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(
            if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        ),
    ) {
        WorkspaceDownloadRowContent(
            download = download,
            total = download.totalBytes?.takeIf { it > 0 },
            rate = rememberWorkspaceDownloadRate(download).takeIf { maxWidth >= 420.dp },
            state = state,
            showRelativePath = showRelativePath,
            selected = selected,
            controlsEnabled = controlsEnabled,
            onSelect = onSelect,
            onPause = onPause,
            onResume = onResume,
            onRetry = onRetry,
            onCancel = onCancel,
        )
    }
}

private fun WorkspaceDownloadState.workspaceDownloadLabel(): String =
    when (this) {
        WorkspaceDownloadState.FAILED -> "Failed"
        WorkspaceDownloadState.FINALIZING -> "Finalizing"
        WorkspaceDownloadState.PAUSED -> "Paused"
        else -> "Downloading"
    }

@Composable
private fun BoxScope.WorkspaceDownloadRowContent(
    download: WorkspaceDownload,
    total: Long?,
    rate: Long?,
    state: String,
    showRelativePath: Boolean,
    selected: Boolean,
    controlsEnabled: Boolean,
    onSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val paused = download.state == WorkspaceDownloadState.PAUSED
    val failed = download.state == WorkspaceDownloadState.FAILED
    val finalizing = download.state == WorkspaceDownloadState.FINALIZING
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        WorkspaceDownloadRowText(download, total, rate, state, showRelativePath, selected, onSelect)
        WorkspaceDownloadRowActions(paused, failed, finalizing, controlsEnabled, onPause, onResume, onRetry, onCancel)
    }
    WorkspaceDownloadProgress(download, total, paused, finalizing)
}

@Composable
private fun RowScope.WorkspaceDownloadRowText(
    download: WorkspaceDownload,
    total: Long?,
    rate: Long?,
    state: String,
    showRelativePath: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val relativePath = download.relativePath.replace('\\', '/')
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
            if (showRelativePath) relativePath else relativePath.substringAfterLast('/'),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DownloadMetrics(download.downloadedBytes, total, rate)
        if (download.state == WorkspaceDownloadState.FAILED) {
            Text(
                "Failed: ${download.failureMessage ?: "Retry or dismiss."}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WorkspaceDownloadRowActions(
    paused: Boolean,
    failed: Boolean,
    finalizing: Boolean,
    enabled: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    when {
        failed -> IconButton(onClick = onRetry, enabled = enabled) { Icon(Icons.Filled.Refresh, contentDescription = "Retry download") }
        !finalizing ->
            IconButton(onClick = if (paused) onResume else onPause, enabled = enabled) {
                val icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause
                Icon(icon, contentDescription = if (paused) "Resume download" else "Pause download")
            }
    }
    if (!finalizing) {
        IconButton(onClick = onCancel, enabled = enabled) {
            Icon(Icons.Filled.Close, contentDescription = if (failed) "Dismiss failed download" else "Cancel download")
        }
    }
}

@Composable
private fun BoxScope.WorkspaceDownloadProgress(
    download: WorkspaceDownload,
    total: Long?,
    paused: Boolean,
    finalizing: Boolean,
) {
    val indicator = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
    when {
        finalizing -> LinearProgressIndicator(modifier = indicator)
        total != null ->
            LinearProgressIndicator(
                progress = { (download.downloadedBytes.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                modifier = indicator,
            )
        !paused -> LinearProgressIndicator(modifier = indicator)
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
