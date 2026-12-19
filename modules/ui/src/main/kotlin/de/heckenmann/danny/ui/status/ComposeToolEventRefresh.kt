/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package de.heckenmann.danny.ui.status

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.ToolActivity
import de.heckenmann.danny.protocol.ToolActivityPhase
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce

/**
 * Composable that subscribes to [ActivityPort] and calls [onRefresh] when a
 * tool call matching [toolIds] completes successfully.
 *
 * Multiple matching events within [debounceMs] are collapsed into a single
 * refresh call. Only FINISHED events with `result.success == true` trigger
 * a refresh (unless [requireSuccess] is false).
 *
 * @param activityPort Transport-owned activity events
 * @param toolIds Set of tool IDs that should trigger a refresh
 * @param requireSuccess When true (default), only successful tool calls trigger refresh
 * @param debounceMs Debounce window in milliseconds
 * @param onRefresh Callback invoked after a matching tool call completes
 */
@Composable
internal fun ToolEventRefreshEffect(
    activityPort: ActivityPort,
    toolIds: Set<String>,
    requireSuccess: Boolean = true,
    debounceMs: Long = 150L,
    onRefresh: () -> Unit,
) {
    val latestRefresh = rememberUpdatedState(onRefresh)
    val events = remember(activityPort, toolIds, requireSuccess) { MutableSharedFlow<ToolActivity>(extraBufferCapacity = 64) }
    DisposableEffect(activityPort, events) {
        val handle =
            activityPort.addToolListener { event ->
                if (event.phase == ToolActivityPhase.FINISHED &&
                    (event.toolId in toolIds || (event.changedArea == "Files" && "workspace:file" in toolIds)) &&
                    (!requireSuccess || event.success)
                ) {
                    events.tryEmit(event)
                }
            }
        onDispose { handle.close() }
    }
    LaunchedEffect(events, debounceMs) {
        events
            .debounce(debounceMs)
            .collect { latestRefresh.value() }
    }
}
