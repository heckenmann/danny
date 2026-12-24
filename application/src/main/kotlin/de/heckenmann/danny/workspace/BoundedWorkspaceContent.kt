/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Reads only the requested UTF-8 prefix, including for files larger than the JVM heap. */
internal fun readWorkspaceTextPrefix(
    path: Path,
    maximumChars: Int,
): String {
    require(maximumChars > 0) { "Text projection limit must be positive" }
    return Files.newBufferedReader(path, Charsets.UTF_8).use { reader ->
        val text = CharArray(maximumChars)
        var length = 0
        while (length < text.size) {
            val count = reader.read(text, length, text.size - length)
            if (count < 0) break
            length += count
        }
        String(text, 0, length)
    }
}

/** Reads an intentionally small complete payload without trusting metadata to stay unchanged while reading. */
internal fun readWorkspacePreviewBytes(
    path: Path,
    maximumBytes: Long,
): ByteArray {
    require(maximumBytes in 1 until Int.MAX_VALUE.toLong()) { "Invalid workspace preview byte limit" }
    require(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) <= maximumBytes) {
        "File exceeds the $maximumBytes-byte limit for this operation"
    }
    return Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(maximumBytes.toInt() + 1) }.also {
        require(it.size.toLong() <= maximumBytes) { "File exceeds the $maximumBytes-byte limit for this operation" }
    }
}
