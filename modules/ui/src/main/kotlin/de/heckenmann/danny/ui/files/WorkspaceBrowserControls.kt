/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.ui.components.ActionIconButton

/** Groups the workspace browser actions, location, filters, and result count. */
@Composable
internal fun WorkspaceBrowserControls(
    currentDirectory: String,
    query: String,
    searchAllFolders: Boolean,
    onSearchScopeChange: (Boolean) -> Unit,
    typeFilter: String,
    compact: Boolean,
    sort: WorkspaceBrowserSort,
    onSort: (WorkspaceSortColumn) -> Unit,
    totalFiles: Int,
    visibleFiles: Int,
    onImport: () -> Unit,
    onCreateFolder: () -> Unit,
    onOpenParent: () -> Unit,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onNavigate: (String) -> Unit,
    onSync: () -> Unit,
    onQueryChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ActionIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            description = "Previous workspace folder",
            enabled = canGoBack,
            onClick = onGoBack,
        )
        ActionIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowForward,
            description = "Next workspace folder",
            enabled = canGoForward,
            onClick = onGoForward,
        )
        WorkspaceFileImportButton(onImport)
        ActionIconButton(
            icon = Icons.Filled.CreateNewFolder,
            description = "Create folder in current folder",
            onClick = onCreateFolder,
        )
        ActionIconButton(
            icon = Icons.Filled.ArrowUpward,
            description = "Open parent folder",
            enabled = currentDirectory.isNotBlank(),
            onClick = onOpenParent,
        )
        ActionIconButton(
            icon = Icons.Filled.Refresh,
            description = "Sync workspace files",
            onClick = onSync,
        )
        WorkspaceSortMenu(sort, onSort)
    }
    WorkspaceBreadcrumbs(currentDirectory, onNavigate)
    WorkspaceFileFilters(query, typeFilter, compact, onQueryChange, onTypeChange)
    WorkspaceSearchScope(searchAllFolders, onSearchScopeChange)
    Text(
        text = "Folder ${currentDirectory.ifBlank { "/" }} · $totalFiles total · $visibleFiles visible",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WorkspaceSortMenu(
    sort: WorkspaceBrowserSort,
    onSort: (WorkspaceSortColumn) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ActionIconButton(
            icon = Icons.AutoMirrored.Filled.Sort,
            description = "Sort workspace files",
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WorkspaceSortColumn.entries.forEach { column ->
                val label =
                    when {
                        sort.column != column -> column.label
                        sort.descending -> "${column.label}, descending"
                        else -> "${column.label}, ascending"
                    }
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSort(column)
                    },
                )
            }
        }
    }
}
