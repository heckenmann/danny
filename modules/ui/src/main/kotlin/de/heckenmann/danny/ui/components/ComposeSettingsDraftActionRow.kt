/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/** Renders the shared secondary-reset and primary-save actions for a staged settings draft. */
@Composable
internal fun settingsDraftActionRow(
    hasUnsavedChanges: Boolean,
    saving: Boolean,
    canSave: Boolean = true,
    onReset: () -> Unit,
    onSave: () -> Unit,
    saveActionLabel: String = "Save changes",
) {
    val resetLabel = "Reset changes"
    val saveLabel = if (saving) "Saving..." else saveActionLabel
    val resetEnabled = hasUnsavedChanges && !saving
    val saveEnabled = resetEnabled && canSave
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val textMeasurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val labelWidth =
            with(LocalDensity.current) {
                (
                    textMeasurer.measure(resetLabel, style, maxLines = 1).size.width +
                        textMeasurer.measure(saveActionLabel, style, maxLines = 1).size.width
                ).toDp()
            }
        val padding = ButtonDefaults.ContentPadding
        val direction = LocalLayoutDirection.current
        val buttonChrome = padding.calculateLeftPadding(direction) + padding.calculateRightPadding(direction) + 32.dp
        val gap = 8.dp
        val showLabels = maxWidth >= labelWidth + buttonChrome * 2 + gap
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showLabels) {
                resetActionButton(label = resetLabel, onClick = onReset, enabled = resetEnabled)
                saveActionButton(label = saveLabel, onClick = onSave, enabled = saveEnabled)
            } else {
                ActionIconButton(Icons.Filled.Close, resetLabel, onReset, enabled = resetEnabled)
                ActionIconButton(
                    Icons.Filled.Check,
                    saveLabel,
                    onSave,
                    enabled = saveEnabled,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
