/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.contextMenuOpenDetector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round

internal class FileContextAction(
    val title: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WorkspaceContextMenu(
    items: () -> List<FileContextAction>,
    content: @Composable () -> Unit,
) {
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    Box(
        modifier = Modifier.contextMenuOpenDetector(enabled = anchor == null) { anchor = it.round() },
        propagateMinConstraints = true,
    ) {
        content()
        anchor?.let { position ->
            Box(Modifier.wrapContentSize(Alignment.TopStart).offset { position }.size(0.dp)) {
                DropdownMenu(expanded = true, onDismissRequest = { anchor = null }) {
                    items().forEach { action ->
                        FileMenuItem(action.title, action.icon) {
                            anchor = null
                            action.onClick()
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FileMenuItem(
    title: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(title) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        enabled = enabled,
        onClick = onClick,
    )
}
