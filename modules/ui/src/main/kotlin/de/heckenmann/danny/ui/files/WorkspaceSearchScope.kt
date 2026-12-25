/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import de.heckenmann.danny.protocol.WorkspaceDownload
import de.heckenmann.danny.protocol.WorkspaceFile

/** Offers a recursive file search without moving out of the current folder. */
@Composable
internal fun WorkspaceSearchScope(
    allFolders: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.minimumInteractiveComponentSize().toggleable(
                value = allFolders,
                role = Role.Checkbox,
                onValueChange = onChange,
            ),
    ) {
        Checkbox(checked = allFolders, onCheckedChange = null)
        Text("Search all folders")
    }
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

    fun downloads(active: List<WorkspaceDownload>): List<WorkspaceDownload> =
        if (crossFolder) active.filter { it.relativePath.replace('\\', '/').contains(query, ignoreCase = true) } else active
}
