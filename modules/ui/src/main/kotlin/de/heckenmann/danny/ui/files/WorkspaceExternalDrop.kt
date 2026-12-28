/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.unit.dp
import java.io.File
import java.net.URI

/** Accepts explicitly dropped local files and passes them to the streamed import flow. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.workspaceExternalDrop(
    enabled: Boolean,
    onDrop: (List<File>) -> Unit,
): Modifier {
    val currentDrop by rememberUpdatedState(onDrop)
    val currentEnabled by rememberUpdatedState(enabled)
    var highlighted by remember { mutableStateOf(false) }
    val target =
        remember {
            object : DragAndDropTarget {
                override fun onEntered(event: DragAndDropEvent) {
                    highlighted = true
                }

                override fun onExited(event: DragAndDropEvent) {
                    highlighted = false
                }

                override fun onEnded(event: DragAndDropEvent) {
                    highlighted = false
                }

                override fun onDrop(event: DragAndDropEvent): Boolean {
                    if (!currentEnabled) return false
                    val data = runCatching { event.dragData() as? DragData.FilesList }.getOrNull() ?: return false
                    val uris = runCatching { data.readFiles() }.getOrNull() ?: return false
                    val files = workspaceDroppedFiles(uris) ?: return false
                    if (files.isEmpty()) return false
                    currentDrop(files)
                    return true
                }
            }
        }
    val highlight = if (highlighted && enabled) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier
    return then(highlight).dragAndDropTarget(shouldStartDragAndDrop = {
        currentEnabled &&
            runCatching { it.dragData() is DragData.FilesList }.getOrDefault(false)
    }, target = target)
}

/** Converts a complete native file payload or rejects the whole malformed drop. */
internal fun workspaceDroppedFiles(uris: List<String>): List<File>? = runCatching { uris.map { File(URI(it)) } }.getOrNull()
