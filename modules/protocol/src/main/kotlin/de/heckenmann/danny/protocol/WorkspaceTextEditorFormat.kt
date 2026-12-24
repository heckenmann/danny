/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import java.util.Locale

/** Shared format hints for managed text documents. A hint alone does not make the file bytes editable. */
enum class WorkspaceTextEditorFormat {
    PLAIN_TEXT,
    MARKDOWN,
    CSV,
    JSON,
    XML,
    KOTLIN,
    JAVA,
}

private val editorFormatsByExtension =
    mapOf(
        "txt" to WorkspaceTextEditorFormat.PLAIN_TEXT,
        "log" to WorkspaceTextEditorFormat.PLAIN_TEXT,
        "md" to WorkspaceTextEditorFormat.MARKDOWN,
        "markdown" to WorkspaceTextEditorFormat.MARKDOWN,
        "csv" to WorkspaceTextEditorFormat.CSV,
        "json" to WorkspaceTextEditorFormat.JSON,
        "xml" to WorkspaceTextEditorFormat.XML,
        "kt" to WorkspaceTextEditorFormat.KOTLIN,
        "java" to WorkspaceTextEditorFormat.JAVA,
    )

private val specializedWorkspaceExtensions = setOf("canvas", "draw", "jhd")
private const val CANVAS_DOCUMENT_MEDIA_TYPE = "application/vnd.danny.canvas+xml"

/** Resolves a common editor hint while leaving existing workspace document editors in charge. */
fun workspaceTextEditorFormat(
    relativePath: String,
    mimeType: String,
): WorkspaceTextEditorFormat? {
    val leaf = relativePath.replace('\\', '/').substringAfterLast('/')
    val extension = leaf.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mediaType = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
    if (extension in specializedWorkspaceExtensions || mediaType == CANVAS_DOCUMENT_MEDIA_TYPE) return null
    return editorFormatsByExtension[extension] ?: WorkspaceTextEditorFormat.PLAIN_TEXT.takeIf { mediaType.startsWith("text/") }
}
