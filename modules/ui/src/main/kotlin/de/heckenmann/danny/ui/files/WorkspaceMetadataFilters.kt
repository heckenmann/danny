/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.heckenmann.danny.protocol.WorkspaceFile
import de.heckenmann.danny.ui.components.ActionIconButton
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.modal.ModalDialogLayout
import de.heckenmann.danny.ui.modal.modalPrimaryButton
import de.heckenmann.danny.ui.modal.modalSecondaryButton
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Optional inclusive bounds for the completed files in a browser listing. */
internal data class WorkspaceMetadataFilters(
    /** Optional case-insensitive file extension without its leading dot. */
    val extension: String = "",
    /** Minimum accepted file size in bytes, inclusive. */
    val minimumBytes: Long? = null,
    /** Maximum accepted file size in bytes, inclusive. */
    val maximumBytes: Long? = null,
    /** Earliest accepted filesystem modification date in the local timezone. */
    val modifiedSince: LocalDate? = null,
    /** Whether entries inside dot-prefixed paths are visible in the browser. */
    val showDotFiles: Boolean = true,
) {
    fun applyTo(files: List<WorkspaceFile>): List<WorkspaceFile> {
        if (this == WorkspaceMetadataFilters()) return files
        val earliest = modifiedSince?.atStartOfDay(ZoneId.systemDefault())?.toInstant()
        return files.filter { file ->
            val suffix = file.relativePath.substringAfterLast('/').substringAfterLast('.', "")
            (extension.isEmpty() || suffix.equals(extension, ignoreCase = true)) &&
                (minimumBytes == null || file.sizeBytes >= minimumBytes) &&
                (maximumBytes == null || file.sizeBytes <= maximumBytes) &&
                (earliest == null || workspaceFileTimestamp(file.modifiedAt)?.let { it >= earliest } == true)
        }
    }
}

/** Adds the filter dialog to the workspace toolbar. */
@Composable
internal fun WorkspaceMetadataFilterButton(
    filters: WorkspaceMetadataFilters,
    modalRequester: ComposeModalRequester,
    onApply: (WorkspaceMetadataFilters) -> Unit,
) {
    ActionIconButton(
        icon = Icons.Filled.Tune,
        description = "Filter workspace file metadata",
        selected = filters != WorkspaceMetadataFilters(),
        onClick = {
            modalRequester.request(
                ComposeContentModal(title = "File metadata filters") { dismiss ->
                    WorkspaceMetadataFilterDialog(filters, dismiss) {
                        onApply(it)
                        dismiss()
                    }
                },
            )
        },
    )
}

@Composable
private fun WorkspaceMetadataFilterDialog(
    filters: WorkspaceMetadataFilters,
    onCancel: () -> Unit,
    onApply: (WorkspaceMetadataFilters) -> Unit,
) {
    var extension by remember { mutableStateOf(filters.extension) }
    var minimum by remember { mutableStateOf(filters.minimumBytes?.toString().orEmpty()) }
    var maximum by remember { mutableStateOf(filters.maximumBytes?.toString().orEmpty()) }
    var modifiedSince by remember { mutableStateOf(filters.modifiedSince?.toString().orEmpty()) }
    var showDotFiles by remember { mutableStateOf(filters.showDotFiles) }
    val minBytes = minimum.trim().toLongOrNull()?.takeIf { it >= 0 }
    val maxBytes = maximum.trim().toLongOrNull()?.takeIf { it >= 0 }
    val date = workspaceFilterDate(modifiedSince.trim())
    val invalidMinimum = minimum.isNotBlank() && minBytes == null
    val invertedRange = minBytes != null && maxBytes != null && minBytes > maxBytes
    val invalidMaximum = maximum.isNotBlank() && (maxBytes == null || invertedRange)
    val invalidDate = modifiedSince.isNotBlank() && date == null
    ModalDialogLayout(
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceFilterField("File extension", extension, { extension = it })
                WorkspaceFilterField("Minimum size (B)", minimum, { minimum = it }, invalidMinimum)
                WorkspaceFilterField("Maximum size (B)", maximum, { maximum = it }, invalidMaximum)
                WorkspaceFilterField("Modified since (YYYY-MM-DD)", modifiedSince, { modifiedSince = it }, invalidDate)
                WorkspaceDotFileVisibility(showDotFiles) { showDotFiles = it }
                workspaceFilterError(invertedRange, invalidMinimum || invalidMaximum, invalidDate)
                    ?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalSecondaryButton(label = "Clear filters", onClick = { onApply(WorkspaceMetadataFilters()) })
            modalPrimaryButton(
                label = "Apply filters",
                enabled = !invalidMinimum && !invalidMaximum && !invalidDate,
                onClick = { onApply(WorkspaceMetadataFilters(extension.trim().removePrefix("."), minBytes, maxBytes, date, showDotFiles)) },
            )
        },
    )
}

@Composable
private fun WorkspaceDotFileVisibility(
    showDotFiles: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(showDotFiles, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = showDotFiles, onCheckedChange = null)
        Text("Show dot-prefixed files and folders")
    }
}

private fun workspaceFilterError(
    invertedRange: Boolean,
    invalidSize: Boolean,
    invalidDate: Boolean,
): String? =
    when {
        invertedRange -> "Maximum size must be at least the minimum size."
        invalidSize -> "Enter a non-negative whole number of bytes."
        invalidDate -> "Enter a valid date in YYYY-MM-DD format."
        else -> null
    }

@Composable
private fun WorkspaceFilterField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    invalid: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        isError = invalid,
        singleLine = true,
    )
}

private fun workspaceFilterDate(value: String): LocalDate? =
    try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
