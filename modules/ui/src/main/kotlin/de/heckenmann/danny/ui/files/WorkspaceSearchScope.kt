/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.ui.components.ActionIconButton

/** Offers a recursive file search without moving out of the current folder. */
@Composable
internal fun WorkspaceSearchScope(
    query: String,
    onQueryChange: (String) -> Unit,
    allFolders: Boolean,
    onChange: (Boolean) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        label = { Text("Search files") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            ActionIconButton(
                icon = Icons.Filled.AccountTree,
                description = "Search all folders",
                selected = allFolders,
                onClick = { onChange(!allFolders) },
            )
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    )
}

/** Applies the chosen search scope to the existing workspace snapshot. */
internal data class WorkspaceFileSearchScope(
    /** Current metadata query; a blank query always shows the normal folder view. */
    val query: String,
    /** Whether a non-blank query traverses all workspace folders. */
    val allFolders: Boolean,
) {
    /** Whether the current query displays matches from the entire workspace. */
    val crossFolder: Boolean get() = allFolders && query.isNotBlank()

    fun candidates(
        workspace: List<WorkspaceFile>,
        folder: List<WorkspaceFile>,
    ): List<WorkspaceFile> = if (crossFolder) workspace else folder

    @Composable
    fun visibleDownloads(
        active: List<WorkspaceDownload>,
        showDotFiles: Boolean,
        visibleFiles: List<WorkspaceFile>,
    ): List<WorkspaceDownload> =
        androidx.compose.runtime.remember(active, this, showDotFiles, visibleFiles) {
            val paths = visibleFiles.mapTo(hashSetOf()) { it.relativePath.replace('\\', '/') }
            downloads(workspaceVisiblePaths(active, showDotFiles) { it.relativePath }, paths)
        }

    fun downloads(
        active: List<WorkspaceDownload>,
        matchingPaths: Set<String> = emptySet(),
    ): List<WorkspaceDownload> =
        if (crossFolder) {
            active.filter {
                val path = it.relativePath.replace('\\', '/')
                path in matchingPaths ||
                    path.contains(query.trim(), ignoreCase = true)
            }
        } else {
            active
        }
}
