/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.tables

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.heckenmann.danny.protocol.WorkspaceTableImportPort
import de.heckenmann.danny.ui.components.ButtonLabel
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher

/** The client handles local paths; only private upload bytes leave the chooser. */
@Composable
internal fun TableLocalImportButton(
    importer: WorkspaceTableImportPort,
    state: TablePanelState,
    actions: TablePanelActions,
) {
    var browsing by remember { mutableStateOf(false) }
    val picker =
        rememberFilePickerLauncher(
            type = FileKitType.File(),
            dialogSettings = FileKitDialogSettings.createDefault().copy(title = "Choose a Danny table, ODS or XLSX workbook"),
            onError = {
                browsing = false
                state.status = "Could not open the table file picker. Try again."
            },
        ) { selected: PlatformFile? ->
            browsing = false
            actions.previewLocalImport(importer, selected?.file?.toPath())
        }
    TextButton(
        onClick = {
            browsing = true
            picker.launch()
        },
        enabled = !state.busy && !browsing,
    ) { ButtonLabel(Icons.Filled.FileOpen, "Import file") }
}
