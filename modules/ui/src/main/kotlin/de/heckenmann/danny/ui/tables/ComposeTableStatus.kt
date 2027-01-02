/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import de.heckenmann.danny.protocol.WorkspaceTableFormat

/** Keep the grid stationary when save, import or conflict feedback appears or clears. */
@Composable
internal fun TableStatus(state: TablePanelState) {
    val style = MaterialTheme.typography.bodySmall
    val height = with(LocalDensity.current) { style.lineHeight.toDp() * 2 }
    val draft = state.draft
    val restricted = draft?.format == WorkspaceTableFormat.ODS && draft.readOnlyCells.isNotEmpty()
    key(state.remoteChange, state.status, restricted) {
        Column(Modifier.fillMaxWidth().height(height).verticalScroll(rememberScrollState())) {
            if (state.remoteChange) {
                Text(
                    "This table changed elsewhere. Your draft has not been overwritten.",
                    color = MaterialTheme.colorScheme.error,
                    style = style,
                )
            }
            if (state.status.isNotEmpty()) Text(state.status, style = style)
            if (restricted) {
                Text("Formula cells and merged-cell placeholders are read-only to preserve the spreadsheet.", style = style)
            }
        }
    }
}
