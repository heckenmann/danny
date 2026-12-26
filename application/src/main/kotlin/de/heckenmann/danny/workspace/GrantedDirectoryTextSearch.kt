/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal const val MAX_STREAMING_GREP_FILES = 1_000
internal const val MAX_STREAMING_GREP_MATCHES = 200
internal const val STREAMING_GREP_BUDGET_NANOS = 60_000_000_000L
private const val BLOCK_CHARS = 8_192
private const val MAX_SNIPPET_CHARS = 240

/** Searches UTF-8 files within one shared time, file, and result budget. */
internal fun <T> searchGrantedDirectoryText(
    root: Path,
    query: String,
    open: (Path) -> FileContentRead,
    match: (Path, Int, String) -> T,
): List<T> {
    require(query.isNotBlank() && query.length <= MAX_WORKSPACE_SEARCH_QUERY_CHARS) { "Invalid directory search query length" }
    val deadline = System.nanoTime() + STREAMING_GREP_BUDGET_NANOS
    val matches = mutableListOf<T>()
    Files.walk(root).use { paths ->
        val files = paths.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.limit(MAX_STREAMING_GREP_FILES.toLong()).iterator()
        while (matches.size < MAX_STREAMING_GREP_MATCHES && files.hasNext()) {
            val file = files.next()
            scanFileTextLines(query, MAX_STREAMING_GREP_MATCHES - matches.size, deadline) { open(file) }
                .forEach { (line, snippet) -> matches += match(file, line, snippet) }
        }
    }
    return matches
}

/** Streams matching lines from one bounded owner-scoped file session. */
internal fun scanFileTextLines(
    query: String,
    maximumMatches: Int,
    deadline: Long,
    open: () -> FileContentRead,
): List<Pair<Int, String>> =
    try {
        val scanner = StreamingLineScanner(query, maximumMatches)
        open().use { content ->
            InputStreamReader(RangeTextInput(content), Charsets.UTF_8.newDecoder()).use {
                scanner.scan(it, deadline)
            }
            // Do not publish buffered results until the owner revalidates the file.
            content.readRange(content.sizeBytes, 1)
        }
        scanner.matches
    } catch (_: CharacterCodingException) {
        // Binary and malformed UTF-8 files are not directory text results.
        emptyList()
    }

private class StreamingLineScanner(
    private val query: String,
    private val maximumMatches: Int,
) {
    val matches = mutableListOf<Pair<Int, String>>()
    private var line = 1
    private var priorCr = false
    private var found = false
    private var prefix = ""
    private var tail = ""

    fun scan(
        reader: InputStreamReader,
        deadline: Long,
    ) {
        val buffer = CharArray(BLOCK_CHARS)
        while (matches.size < maximumMatches) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("File search cancelled.")
            if (System.nanoTime() - deadline >= 0) throw InterruptedIOException("File search exceeded its time budget.")
            val count = reader.read(buffer)
            if (count < 0) break
            accept(buffer, count)
        }
        if (matches.size < maximumMatches && found) matches += line to prefix
    }

    private fun accept(
        chars: CharArray,
        count: Int,
    ) {
        var start = 0
        for (i in 0 until count) {
            val c = chars[i]
            if (c == '\r' || c == '\n') {
                append(chars, start, i)
                if (c == '\r' || !priorCr) finishLine()
                start = i + 1
                if (matches.size == maximumMatches) return
            }
            priorCr = c == '\r'
        }
        append(chars, start, count)
    }

    private fun append(
        chars: CharArray,
        start: Int,
        end: Int,
    ) {
        if (end <= start) return
        if (prefix.length < MAX_SNIPPET_CHARS) {
            prefix += String(chars, start, minOf(end - start, MAX_SNIPPET_CHARS - prefix.length))
        }
        if (!found) {
            val window = tail + String(chars, start, end - start)
            found = window.contains(query, ignoreCase = true)
            tail = if (found) "" else window.takeLast(query.length - 1)
        }
    }

    private fun finishLine() {
        if (found) matches += line to prefix
        line++
        found = false
        prefix = ""
        tail = ""
    }
}
