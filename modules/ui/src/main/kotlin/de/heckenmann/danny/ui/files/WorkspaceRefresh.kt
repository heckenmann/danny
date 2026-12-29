/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.ui.components.ButtonLabel
import de.heckenmann.danny.ui.status.PanelStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Keeps progress polling separate from the full folder refresh and coalesces burst notifications. */
@Composable
internal fun rememberWorkspaceRefresh(
    port: WorkspaceFilePort,
    refreshWorkspace: suspend () -> Unit,
    refreshDownloadProgress: suspend () -> Boolean,
): () -> Unit {
    val latestWorkspaceRefresh = rememberUpdatedState(refreshWorkspace)
    val latestProgressRefresh = rememberUpdatedState(refreshDownloadProgress)
    val refreshRequests = remember(port) { Channel<Unit>(Channel.CONFLATED) }
    val refresh: () -> Unit = { refreshRequests.trySend(Unit) }
    val downloadRefreshRequests = remember(port) { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(refreshRequests) {
        latestWorkspaceRefresh.value()
        for (request in refreshRequests) latestWorkspaceRefresh.value()
    }
    LaunchedEffect(downloadRefreshRequests) {
        for (request in downloadRefreshRequests) {
            delay(100)
            if (latestProgressRefresh.value()) refresh()
        }
    }
    DisposableEffect(port) {
        val downloadHandle =
            port.addDownloadListener {
                downloadRefreshRequests.trySend(Unit)
            }
        val activityHandle =
            port.addListener {
                refresh()
            }
        onDispose {
            refreshRequests.close()
            downloadRefreshRequests.close()
            downloadHandle.close()
            activityHandle.close()
        }
    }
    return refresh
}

/** Keeps a recoverable metadata error visible independently of other file operations. */
@Composable
internal fun WorkspaceRefreshStatus(
    status: String,
    failed: Boolean,
    refreshing: Boolean,
    onRetry: () -> Unit,
) {
    if (!failed) {
        PanelStatus(status)
        return
    }

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            PanelStatus("Workspace metadata could not be refreshed. Synchronize the workspace or retry.")
        }
        TextButton(onClick = onRetry, enabled = !refreshing) { ButtonLabel(Icons.Filled.Refresh, "Retry refresh", maxLines = 1) }
    }
}
