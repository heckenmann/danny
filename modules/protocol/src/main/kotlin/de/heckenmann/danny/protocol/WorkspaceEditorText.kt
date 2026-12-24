/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Maximum UTF-8 size of a managed text editor document over the desktop transport. */
const val MAX_WORKSPACE_EDITOR_TEXT_BYTES: Int = 4 * MAX_FILE_CONTENT_RANGE_BYTES

/** Managed document loaded through the workspace editor rather than a host path. */
data class WorkspaceEditorText(
    /** Presentation hint shared by the server, desktop, and workspace tools. */
    val format: WorkspaceTextEditorFormat,
    /** Complete text or a bounded preview. */
    val text: String,
    /** Digest of the complete revision, or null when the view is read-only. */
    val revision: String?,
)

/** Distinguishes a successfully saved record from a stale or competing revision. */
sealed interface WorkspaceEditorSaveResult {
    /** Updated metadata of the same workspace record. */
    data class Saved(
        /** Record returned after both the file and its metadata were saved. */
        val file: WorkspaceFile,
    ) : WorkspaceEditorSaveResult

    /** The caller must reload the current revision before asking the user to retry. */
    data object Conflict : WorkspaceEditorSaveResult
}
