/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.components.ActionIconButton
import de.heckenmann.danny.ui.status.PanelStatus

internal const val SVG_WARNING_PREFIX = "Imported SVG with warnings\n"

@Composable
internal fun CanvasStatus(status: String) {
    if (!status.startsWith(SVG_WARNING_PREFIX)) {
        PanelStatus(status)
        return
    }
    var expanded by remember(status) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ActionIconButton(Icons.Filled.Info, "Show SVG import warnings", onClick = { expanded = true })
        Text("SVG imported with warnings", maxLines = 1)
    }
    if (expanded) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text("SVG import warnings") },
            text = {
                Text(status.removePrefix(SVG_WARNING_PREFIX), Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { expanded = false }) { Text("Close") } },
        )
    }
}
