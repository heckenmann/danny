/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.navigation

import androidx.compose.runtime.mutableStateOf
import de.heckenmann.danny.protocol.SettingsSnapshot

/** Keeps unsaved fields alive when users switch Settings destinations. */
internal class SettingsPageDraft {
    val persisted = mutableStateOf(SettingsSnapshot())
    val draft = mutableStateOf(SettingsSnapshot())
    val loaded = mutableStateOf(false)
    val saving = mutableStateOf(false)
    val status = mutableStateOf("Loading settings...")
}
