/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.DirectoryChangePort
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserEntry
import de.heckenmann.danny.protocol.GrantedDirectoryBrowserPort
import de.heckenmann.danny.ui.components.PanelSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

/** Shows an authoritative listing without touching other workspace panels. */
@Composable
internal fun GrantedDirectoryBrowser(
    grant: DirectoryGrantView,
    browser: GrantedDirectoryBrowserPort,
    changes: DirectoryChangePort?,
    acceptFile: (String) -> Boolean = { true },
    onSelectFile: ((String) -> Unit)? = null,
    onClose: () -> Unit,
) {
    var directory by remember(grant.id) { mutableStateOf("") }
    var watching by remember(grant.id, changes) { mutableStateOf(changes != null) }
    val requests = remember(grant.id, browser, directory) { Channel<Unit>(Channel.CONFLATED) }
    val currentDirectory by rememberUpdatedState(directory)
    val currentRequests by rememberUpdatedState(requests)
    LaunchedEffect(grant.id, changes) {
        if (changes != null) {
            try {
                changes.watchDirectoryChanges(grant.id).collect { batch ->
                    if (batch.any { it.affectsDirectory(grant.id, currentDirectory) }) currentRequests.trySend(Unit)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Transport failures are reported without exposing backend paths.
            }
            watching = false
            currentRequests.trySend(Unit)
        }
    }

    PanelSection("Files: ${grant.displayName}") {
        Text(directory.ifEmpty { "Grant root" }, style = MaterialTheme.typography.labelLarge)
        if (!watching) Text("Live updates unavailable. You can still refresh this folder.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { directory = directory.substringBeforeLast('/', "") }, enabled = directory.isNotEmpty()) { Text("Up") }
            TextButton(onClick = { requests.trySend(Unit) }) { Text("Refresh") }
            TextButton(onClick = onClose) { Text("Close files") }
        }
        key(grant.id, directory, browser) {
            GrantedDirectoryContents(grant.id, directory, browser, requests, acceptFile, onSelectFile) { directory = it }
        }
    }
}

@Composable
private fun GrantedDirectoryContents(
    grantId: String,
    directory: String,
    browser: GrantedDirectoryBrowserPort,
    requests: Channel<Unit>,
    acceptFile: (String) -> Boolean,
    onSelectFile: ((String) -> Unit)?,
    onNavigate: (String) -> Unit,
) {
    var entries by remember { mutableStateOf(emptyList<GrantedDirectoryBrowserEntry>()) }
    var failure by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(requests) {
        requests.trySend(Unit)
        for (request in requests) {
            try {
                entries =
                    withContext(Dispatchers.IO) {
                        browser.listGrantedDirectory(grantId, directory)
                    }.filter {
                        it.directory || acceptFile(it.relativePath)
                    }.sortedWith(compareByDescending<GrantedDirectoryBrowserEntry> { it.directory }.thenBy { it.relativePath })
                failure = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                entries = emptyList()
                failure = "This folder is unavailable. Go up or refresh to try again."
            }
            loaded = true
        }
    }
    when {
        failure != null -> Text(requireNotNull(failure), color = MaterialTheme.colorScheme.error)
        !loaded -> Text("Loading folder…")
        entries.isEmpty() -> Text("This folder is empty.")
        else ->
            LazyColumn(state = rememberLazyListState(), modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(entries, key = { it.relativePath }) { entry ->
                    val name = entry.relativePath.substringAfterLast('/')
                    if (entry.directory) {
                        TextButton(onClick = { onNavigate(entry.relativePath) }) { Text(name) }
                    } else if (onSelectFile != null) {
                        TextButton(onClick = { onSelectFile(entry.relativePath) }) { Text(name) }
                    } else {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
    }
}
