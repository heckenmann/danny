/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.util.HexFormat

/** Complete, bounded UTF-8 content and the digest of those exact bytes. */
internal data class EditableTextSnapshot(
    /** The complete decoded file, never a preview or a truncated prefix. */
    val text: String,
    /** Lowercase SHA-256 of the bytes that produced [text]. */
    val sha256: String,
)

/** Reads a complete editable document using the owning filesystem's guarded read. */
internal fun FileContentRead.readEditableText(maximumBytes: Int): EditableTextSnapshot {
    require(sizeBytes in 0..maximumBytes.toLong()) { "FILE_TOO_LARGE: text editing requires a complete bounded document" }
    val bytes = readPrefix(maximumBytes)
    require(bytes.size.toLong() == sizeBytes) { "WRITE_CONFLICT: document changed while reading" }
    val text =
        try {
            Charsets.UTF_8
                .newDecoder()
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            throw IllegalArgumentException("INVALID_TEXT: the file is not valid UTF-8")
        }
    return EditableTextSnapshot(text, textContentDigest(bytes))
}

/** Computes the optimistic write precondition from exactly the file bytes. */
internal fun textContentDigest(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
