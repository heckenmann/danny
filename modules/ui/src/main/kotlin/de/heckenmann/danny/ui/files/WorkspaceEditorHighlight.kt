/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat

private const val HIGHLIGHT_CHARACTER_LIMIT = 32_768
private val jsonToken =
    Regex(""" "(?:[^"\\\r\n]|\\.)*" | \b(?:true|false|null)\b | -?\d+(?:\.\d+)?(?:[eE][+-]?\d+)? """, RegexOption.COMMENTS)
private val xmlToken = Regex("""</?[A-Za-z_][A-Za-z0-9_:.-]*|/?>|&[A-Za-z0-9#]+;|"[^"\r\n]*"|'[^'\r\n]*'""")
private val sourceToken =
    Regex(
        """"(?:[^"\\\r\n]|\\.)*"|//[^\r\n]*|\b(?:class|interface|enum|package|import|public|private|internal|final|static|void|new|null|true|false|return|if|else|when|for|while|fun|val|var|object|override|data|record)\b""",
    )
private val markdownToken = Regex("""^#{1,6}[ \t]+[^\r\n]*|\x60[^\x60\r\n]+\x60""", RegexOption.MULTILINE)
private val csvToken = Regex(""""(?:[^"\r\n]|"")*"|,""")

/** Adds display-only spans to the bounded prefix; text and character offsets remain exactly unchanged. */
internal fun highlightWorkspaceEditorText(
    text: String,
    format: WorkspaceTextEditorFormat,
    accent: Color,
): AnnotatedString {
    val pattern =
        when (format) {
            WorkspaceTextEditorFormat.JSON -> jsonToken
            WorkspaceTextEditorFormat.XML -> xmlToken
            WorkspaceTextEditorFormat.JAVA, WorkspaceTextEditorFormat.KOTLIN -> sourceToken
            WorkspaceTextEditorFormat.MARKDOWN -> markdownToken
            WorkspaceTextEditorFormat.CSV -> csvToken
            WorkspaceTextEditorFormat.PLAIN_TEXT -> return AnnotatedString(text)
        }
    return buildAnnotatedString {
        append(text)
        val style = SpanStyle(color = accent)
        for (match in pattern.findAll(text.take(HIGHLIGHT_CHARACTER_LIMIT))) {
            addStyle(style, match.range.first, match.range.last + 1)
        }
    }
}
