/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.agent.tools.api.ManagedDirectoryScope
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.TextFileWriteIntent
import java.io.InterruptedIOException
import java.nio.file.FileSystems
import java.nio.file.Path

/** One line matched by a bounded workspace text search. */
internal data class WorkspaceTextMatch(
    /** Workspace-relative path of the matching file. */
    val path: String,
    /** One-based line number containing the match. */
    val line: Int,
    /** Bounded text excerpt from the matching line. */
    val snippet: String,
)

/** Finds managed files matching [pattern] below the workspace-relative [path]. */
internal fun WorkspaceFileService.globFiles(
    path: String,
    pattern: String,
): List<WorkspaceFileRecord> {
    require(pattern.isNotBlank()) { "Glob pattern must not be blank" }
    val scope = ManagedDirectoryScope.parse(path)
    val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
    return listFiles()
        .asSequence()
        .filter { scope.contains(it.relativePath) }
        .filter { record -> matcher.matches(Path.of(scope.pathWithin(record.relativePath))) }
        .take(MAX_GLOB_MATCHES)
        .toList()
}

/** Searches bounded managed text files below [path] line by line. */
internal fun WorkspaceFileService.grepText(
    query: String,
    path: String,
): List<WorkspaceTextMatch> {
    require(query.isNotBlank() && query.length <= MAX_WORKSPACE_SEARCH_QUERY_CHARS) { "Invalid workspace search query length" }
    val scope = ManagedDirectoryScope.parse(path)
    val deadline = System.nanoTime() + STREAMING_GREP_BUDGET_NANOS
    val matches = mutableListOf<WorkspaceTextMatch>()
    val records = listFiles().asSequence().filter { scope.contains(it.relativePath) }.take(MAX_STREAMING_GREP_FILES)
    for (record in records) {
        if (matches.size == MAX_STREAMING_GREP_MATCHES) break
        val lines =
            try {
                scanFileTextLines(query, MAX_STREAMING_GREP_MATCHES - matches.size, deadline) { rangeSource(record.id).openFileRead() }
            } catch (cancelled: InterruptedIOException) {
                throw cancelled
            } catch (_: Exception) {
                // An unavailable or concurrently replaced record is not a verified match.
                emptyList()
            }
        lines.forEach { (line, snippet) -> matches += WorkspaceTextMatch(record.relativePath, line, snippet) }
    }
    return matches
}

/** Replaces exactly one [oldText] occurrence in a managed workspace file. */
internal fun WorkspaceFileService.replaceText(
    path: String,
    oldText: String,
    newText: String,
): WorkspaceFileRecord {
    require(oldText.isNotEmpty()) { "oldText must not be empty" }
    val record = requireFileWithoutContent(null, path)
    val observed = rangeSource(record.id).openFileRead().use { it.readEditableText(MAX_EDITABLE_WORKSPACE_BYTES) }
    val current = observed.text
    val firstIndex = current.indexOf(oldText)
    require(firstIndex >= 0) { "oldText not found" }
    require(current.indexOf(oldText, firstIndex + oldText.length) < 0) { "oldText must occur exactly once" }
    return replaceTextAtRevision(
        record.relativePath,
        current.replaceRange(firstIndex, firstIndex + oldText.length, newText),
        MAX_EDITABLE_WORKSPACE_BYTES,
        TextFileWriteIntent.Replace(observed.sha256),
    )
}

private const val MAX_GLOB_MATCHES = 500

private const val MAX_EDITABLE_WORKSPACE_BYTES = 256 * 1024
