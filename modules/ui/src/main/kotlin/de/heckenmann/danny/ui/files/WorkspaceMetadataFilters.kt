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
    /** Latest accepted filesystem modification date in the local timezone. */
    val modifiedThrough: LocalDate? = null,
) {
    fun applyTo(files: List<WorkspaceFile>): List<WorkspaceFile> {
        if (this == WorkspaceMetadataFilters()) return files
        val zone = ZoneId.systemDefault()
        val earliest = modifiedSince?.atStartOfDay(zone)?.toInstant()
        return files.filter { file ->
            val suffix = file.relativePath.substringAfterLast('/').substringAfterLast('.', "")
            val modifiedInRange =
                if (earliest == null && modifiedThrough == null) {
                    true
                } else {
                    workspaceFileTimestamp(file.modifiedAt)?.let { modifiedAt ->
                        (earliest == null || modifiedAt >= earliest) &&
                            (modifiedThrough == null || modifiedAt.atZone(zone).toLocalDate() <= modifiedThrough)
                    } == true
                }
            (extension.isEmpty() || suffix.equals(extension, ignoreCase = true)) &&
                (minimumBytes == null || file.sizeBytes >= minimumBytes) &&
                (maximumBytes == null || file.sizeBytes <= maximumBytes) &&
                modifiedInRange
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
    var modifiedThrough by remember { mutableStateOf(filters.modifiedThrough?.toString().orEmpty()) }
    var showDotFiles by remember { mutableStateOf(filters.showDotFiles) }
    val validation = workspaceMetadataFilterValidation(minimum, maximum, modifiedSince, modifiedThrough)
    ModalDialogLayout(
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceFilterField("File extension", extension, { extension = it })
                WorkspaceFilterField("Minimum size (B)", minimum, { minimum = it }, validation.invalidMinimum)
                WorkspaceFilterField(
                    "Maximum size (B)",
                    maximum,
                    { maximum = it },
                    validation.invalidMaximum,
                )
                WorkspaceFilterField(
                    "Modified from (YYYY-MM-DD)",
                    modifiedSince,
                    { modifiedSince = it },
                    validation.invalidFromDate,
                )
                WorkspaceFilterField(
                    "Modified through (YYYY-MM-DD)",
                    modifiedThrough,
                    { modifiedThrough = it },
                    validation.invalidThroughDate,
                )
                WorkspaceDotFileVisibility(showDotFiles) { showDotFiles = it }
                validation.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalSecondaryButton(label = "Clear filters", onClick = { onApply(WorkspaceMetadataFilters()) })
            modalPrimaryButton(
                label = "Apply filters",
                enabled = validation.canApply,
                onClick = {
                    onApply(
                        WorkspaceMetadataFilters(
                            extension = extension.trim().removePrefix("."),
                            minimumBytes = validation.minimumBytes,
                            maximumBytes = validation.maximumBytes,
                            modifiedSince = validation.fromDate,
                            showDotFiles = showDotFiles,
                            modifiedThrough = validation.throughDate,
                        ),
                    )
                },
            )
        },
    )
}

/** Parsed filter values and the UI state needed to apply them safely. */
private data class WorkspaceMetadataFilterValidation(
    /** Parsed inclusive minimum size. */
    val minimumBytes: Long?,
    /** Parsed inclusive maximum size. */
    val maximumBytes: Long?,
    /** Parsed inclusive local from date. */
    val fromDate: LocalDate?,
    /** Parsed inclusive local through date. */
    val throughDate: LocalDate?,
    /** Whether the minimum size field is invalid. */
    val invalidMinimum: Boolean,
    /** Whether the maximum size field is invalid. */
    val invalidMaximum: Boolean,
    /** Whether the from date field is invalid. */
    val invalidFromDate: Boolean,
    /** Whether the through date field is invalid. */
    val invalidThroughDate: Boolean,
    /** Whether all filter values can be applied. */
    val canApply: Boolean,
    /** First validation error to show. */
    val error: String?,
)

private fun workspaceMetadataFilterValidation(
    minimum: String,
    maximum: String,
    modifiedSince: String,
    modifiedThrough: String,
): WorkspaceMetadataFilterValidation {
    val minimumBytes = minimum.trim().toLongOrNull()?.takeIf { it >= 0 }
    val maximumBytes = maximum.trim().toLongOrNull()?.takeIf { it >= 0 }
    val fromDate = workspaceFilterDate(modifiedSince.trim())
    val throughDate = workspaceFilterDate(modifiedThrough.trim())
    val invalidMinimum = minimum.isNotBlank() && minimumBytes == null
    val invertedSizeRange = minimumBytes != null && maximumBytes != null && minimumBytes > maximumBytes
    val invalidMaximum = maximum.isNotBlank() && (maximumBytes == null || invertedSizeRange)
    val invalidFromDate = modifiedSince.isNotBlank() && fromDate == null
    val invalidThroughDate = modifiedThrough.isNotBlank() && throughDate == null
    val invertedDateRange = fromDate != null && throughDate != null && fromDate > throughDate
    val validInputs = listOf(invalidMinimum, invalidMaximum, invalidFromDate, invalidThroughDate).none { it }
    return WorkspaceMetadataFilterValidation(
        minimumBytes = minimumBytes,
        maximumBytes = maximumBytes,
        fromDate = fromDate,
        throughDate = throughDate,
        invalidMinimum = invalidMinimum,
        invalidMaximum = invalidMaximum,
        invalidFromDate = invalidFromDate,
        invalidThroughDate = invalidThroughDate,
        canApply = validInputs && !invertedDateRange,
        error =
            workspaceFilterError(
                invertedSizeRange,
                invalidMinimum || invalidMaximum,
                invalidFromDate || invalidThroughDate,
                invertedDateRange,
            ),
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
    invertedSizeRange: Boolean,
    invalidSize: Boolean,
    invalidDate: Boolean,
    invertedDateRange: Boolean,
): String? =
    when {
        invertedSizeRange -> "Maximum size must be at least the minimum size."
        invertedDateRange -> "Modified through date must be on or after the modified from date."
        invalidSize -> "Enter a non-negative whole number of bytes."
        invalidDate -> "Enter valid dates in YYYY-MM-DD format."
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
