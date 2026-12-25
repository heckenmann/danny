/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSnapshot
import kotlinx.coroutines.launch

/** Keeps the ready workspace in sync with initial settings and updates from the desktop transport. */
@Composable
internal fun ObserveWorkspaceSettings(
    port: SettingsPort,
    onSettings: (SettingsSnapshot) -> Unit,
) {
    val scope = rememberCoroutineScope()
    DisposableEffect(port) {
        val registration = port.addChangeListener { next -> scope.launch { onSettings(next) } }
        onDispose { registration.close() }
    }
    LaunchedEffect(port) { onSettings(port.snapshotAsync()) }
}
