/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun EditorFileHeading(
    path: String,
    modified: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Description, contentDescription = null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(
                path.substringAfterLast('/'),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            val folder = path.substringBeforeLast('/', "")
            if (folder.isNotEmpty()) {
                Text(
                    folder,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        if (modified) Text("Modified", style = MaterialTheme.typography.labelMedium, color = colors.primary)
    }
}

@Composable
internal fun EditorDocumentSurface(
    editing: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, if (editing) colors.primary else colors.outlineVariant),
    ) {
        Box(Modifier.padding(16.dp)) { content() }
    }
}

/** Keep the document and its controls still for one-line prompts, without exposing blank text to accessibility. */
@Composable
internal fun EditorFeedback(
    discarding: Boolean,
    conflict: Boolean,
    error: String?,
) {
    val style = MaterialTheme.typography.bodyLarge
    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    Box(Modifier.fillMaxWidth().heightIn(min = lineHeight)) {
        when {
            discarding -> Text("Discard your unsaved changes?", style = style)
            error != null -> Text(error, style = style, color = MaterialTheme.colorScheme.error)
            conflict -> Text("The file changed on disk. Your draft is still here.", style = style, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
internal fun EditorActionRow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}
