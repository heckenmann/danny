/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** Decodes UTF-8 without replacing invalid bytes or adding a partial character at a preview boundary. */
internal fun decodeWorkspaceEditorText(
    bytes: ByteArray,
    truncated: Boolean,
): String {
    val decoder = Charsets.UTF_8.newDecoder()
    val destination = CharBuffer.allocate(bytes.size)
    val result = decoder.decode(ByteBuffer.wrap(bytes), destination, !truncated)
    require(!result.isError) { "NOT_EDITABLE_TEXT: file is not valid UTF-8" }
    val text = destination.flip().toString()
    require('\u0000' !in text) { "NOT_EDITABLE_TEXT: file contains NUL characters" }
    return text
}

/** Validates editor input before handing it to the guarded workspace write operation. */
internal fun validateWorkspaceEditorInput(
    text: String,
    maximumBytes: Int,
) {
    require(maximumBytes > 0) { "Editor limit must be positive" }
    require(text.length <= maximumBytes) { "EDITOR_TEXT_TOO_LARGE: text exceeds the editor size limit" }
    require('\u0000' !in text) { "NOT_EDITABLE_TEXT: text contains NUL characters" }
    val encoder = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
    val result = encoder.encode(CharBuffer.wrap(text), ByteBuffer.allocate(maximumBytes), true)
    require(!result.isError) { "NOT_EDITABLE_TEXT: text is not valid Unicode" }
    require(!result.isOverflow) { "EDITOR_TEXT_TOO_LARGE: text exceeds the editor size limit" }
}
