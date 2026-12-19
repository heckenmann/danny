/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.ToolActivity
import de.heckenmann.danny.protocol.ToolActivityPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Opens a hidden Canvas panel after a model tool reports a committed visible drawing change. */
@Composable
internal fun CanvasAutoOpenEffect(
    activity: ActivityPort,
    settings: SettingsPort,
    openCanvasIfClosed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latestOpenCanvas = rememberUpdatedState(openCanvasIfClosed)
    var enabled by remember(settings) { mutableStateOf<Boolean?>(null) }
    var pendingOpen by remember(settings) { mutableStateOf(false) }
    var settingsEventVersion by remember(settings) { mutableStateOf(0) }

    /** Applies a loaded preference and resolves any model change queued during the initial read. */
    fun applySetting(value: Boolean) {
        enabled = value
        if (pendingOpen) {
            pendingOpen = false
            if (value) latestOpenCanvas.value()
        }
    }

    LaunchedEffect(settings) {
        val versionBeforeRead = settingsEventVersion
        val loaded = runCatching { settings.snapshotAsync().autoOpenCanvasOnModelDraw }.getOrDefault(true)
        if (settingsEventVersion == versionBeforeRead) applySetting(loaded)
    }

    DisposableEffect(activity, settings) {
        val settingsSubscription =
            settings.addChangeListener { snapshot ->
                scope.launch(Dispatchers.Main) {
                    settingsEventVersion++
                    applySetting(snapshot.autoOpenCanvasOnModelDraw)
                }
            }
        val activitySubscription =
            activity.addToolListener { event ->
                if (event.shouldAutoOpenCanvas()) {
                    scope.launch {
                        when (enabled) {
                            true -> latestOpenCanvas.value()
                            false -> Unit
                            null -> pendingOpen = true
                        }
                    }
                }
            }
        onDispose {
            settingsSubscription.close()
            activitySubscription.close()
        }
    }
}

/** Returns whether this completed activity represents a successful visible canvas mutation. */
internal fun ToolActivity.shouldAutoOpenCanvas(): Boolean =
    toolId == "canvas" && phase == ToolActivityPhase.FINISHED && success && changedArea == "Canvas"
