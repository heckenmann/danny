/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import de.heckenmann.danny.protocol.workspaceTextEditorFormat

/** Holds the current editor view without a write revision for incomplete previews. */
internal data class WorkspaceEditorRead(
    /** Format hint for choosing the desktop presentation. */
    val format: WorkspaceTextEditorFormat,
    /** Complete document or bounded UTF-8 prefix. */
    val text: String,
    /** Digest of complete bytes, absent for previews that must remain read-only. */
    val revision: String?,
)

/** Loads an editor snapshot using the shared workspace range reader and the file's persistent ID. */
internal fun WorkspaceFileService.readForEditor(
    fileId: String,
    maximumBytes: Int,
): WorkspaceEditorRead {
    // Resolving full metadata here would hash the entire file before a bounded preview.
    // The range source validates the managed path and file revision for every chunk.
    val record = store.getWorkspaceFile(fileId) ?: throw FileRangeSourceChanged()
    val format =
        requireNotNull(workspaceTextEditorFormat(record.relativePath, record.mimeType)) {
            "NOT_EDITABLE_TEXT: file format is not supported by the text editor"
        }
    return rangeSource(fileId).openFileRead().use { source ->
        val bytes = source.readPrefix(maximumBytes)
        if (store.getWorkspaceFile(fileId) != record) throw FileRangeSourceChanged()
        val truncated = source.sizeBytes > bytes.size
        WorkspaceEditorRead(
            format = format,
            text = decodeWorkspaceEditorText(bytes, truncated),
            revision = if (truncated) null else textContentDigest(bytes),
        )
    }
}
