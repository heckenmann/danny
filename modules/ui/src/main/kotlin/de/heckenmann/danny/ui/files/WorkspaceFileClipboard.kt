/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.WorkspaceFile

/** Formats the complete file metadata used by the copy action. */
internal fun WorkspaceFile.toClipboardMetadata(): String =
    buildString {
        appendLine("path=$relativePath")
        appendLine("mimeType=${if (sha256 == null) "not checked" else mimeType}")
        appendLine("sizeBytes=$sizeBytes")
        appendLine("sha256=${sha256 ?: "not calculated"}")
    }.trimEnd()
