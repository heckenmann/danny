/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.MAX_WORKSPACE_EDITOR_TEXT_BYTES
import de.heckenmann.danny.protocol.TextFileWriteIntent
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/** Applies the same size limit and guarded workspace file operations to desktop and tool callers. */
@Component
class WorkspaceTextEditorService(
    private val files: WorkspaceFileService,
    @Value("\${danny.workspace.editor.maximum-bytes:1048576}")
    private val maximumBytes: Int = MAX_WORKSPACE_EDITOR_TEXT_BYTES,
) {
    init {
        require(maximumBytes in 1..MAX_WORKSPACE_EDITOR_TEXT_BYTES) { "Invalid workspace text editor size limit" }
    }

    /** Reads complete UTF-8 bytes or a bounded read-only preview by managed record ID. */
    internal fun read(id: String): WorkspaceEditorRead = files.readForEditor(id, maximumBytes)

    /** Saves complete UTF-8 only while the expected revision remains current. */
    internal fun save(
        id: String,
        text: String,
        revision: TextFileWriteIntent.Replace,
    ): WorkspaceFileRecord = files.saveEditorText(id, text, maximumBytes, revision)
}
