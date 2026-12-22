/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import java.io.InputStreamReader
import java.io.InterruptedIOException

private const val SEARCH_BLOCK_CHARS = 8_192
private const val SNIPPET_PREFIX_CHARS = 80
private const val SNIPPET_SUFFIX_CHARS = 160

/** Finds one compact excerpt without loading the complete text or imposing a per-file size ceiling. */
internal fun FileContentRead.findTextExcerpt(query: String): String? {
    require(query.isNotBlank() && query.length <= MAX_WORKSPACE_SEARCH_QUERY_CHARS) { "Invalid workspace search query length" }
    val excerpt = InputStreamReader(RangeTextInput(this), Charsets.UTF_8.newDecoder()).use { it.findExcerpt(query) }
    // A hit might have been computed entirely from the already buffered part of the last range.
    readRange(sizeBytes, 1)
    return excerpt
}

private fun InputStreamReader.findExcerpt(query: String): String? {
    val block = CharArray(SEARCH_BLOCK_CHARS)
    val overlap = query.length + SNIPPET_PREFIX_CHARS
    var tail = ""
    while (true) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Workspace search cancelled.")
        val count = read(block)
        if (count < 0) return null
        val window = tail + String(block, 0, count)
        val index = window.indexOf(query, ignoreCase = true)
        if (index >= 0) {
            val suffix = CharArray((index + SNIPPET_SUFFIX_CHARS - window.length).coerceAtLeast(0))
            var received = 0
            while (received < suffix.size) {
                val n = read(suffix, received, suffix.size - received)
                if (n < 0) break
                received += n
            }
            return (window + String(suffix, 0, received)).snippet(index)
        }
        tail = window.takeLast(overlap)
    }
}
