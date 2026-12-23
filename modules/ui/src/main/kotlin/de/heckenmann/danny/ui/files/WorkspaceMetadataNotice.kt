/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import de.heckenmann.danny.protocol.WorkspaceFile

/** Explains why a metadata search can omit a file whose content has not been checked. */
@Composable
internal fun WorkspaceMetadataNotice(
    query: String,
    files: List<WorkspaceFile>,
) {
    if (query.isNotBlank() && files.any { it.sha256 == null }) {
        Text("Some file details have not been checked and cannot be searched.")
    }
}
