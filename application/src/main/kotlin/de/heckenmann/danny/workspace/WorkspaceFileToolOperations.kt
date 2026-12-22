/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.TextFileWriteIntent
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
    val scope = normalizedToolPath(path)
    val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
    return listFiles()
        .asSequence()
        .filter { it.isBelow(scope) }
        .filter { record -> matcher.matches(Path.of(record.relativePath.removePrefix("$scope/").ifBlank { record.relativePath })) }
        .take(MAX_GLOB_MATCHES)
        .toList()
}

/** Searches bounded managed text files below [path] line by line. */
internal fun WorkspaceFileService.grepText(
    query: String,
    path: String,
): List<WorkspaceTextMatch> {
    require(query.isNotBlank()) { "Search query must not be blank" }
    val scope = normalizedToolPath(path)
    val matches = mutableListOf<WorkspaceTextMatch>()
    listFiles()
        .asSequence()
        .filter { it.isBelow(scope) }
        .take(MAX_SEARCH_FILES)
        .forEach { record ->
            runCatching { readText(record) }
                .getOrNull()
                ?.lineSequence()
                ?.forEachIndexed { index, line ->
                    if (matches.size < MAX_TEXT_MATCHES && line.contains(query, ignoreCase = true)) {
                        matches += WorkspaceTextMatch(record.relativePath, index + 1, line.take(MAX_SNIPPET_LENGTH))
                    }
                }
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
    val record = requireFile(null, path)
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

private fun normalizedToolPath(path: String): String {
    val normalized = WorkspaceFilePaths.normalizeRelativePath(path)
    val segments = if (normalized.isBlank()) emptyList() else normalized.split('/')
    require(segments.none { it.isBlank() || it == "." || it == ".." }) { "Workspace path must be a relative directory" }
    return normalized
}

private fun WorkspaceFileRecord.isBelow(scope: String): Boolean =
    scope.isBlank() || relativePath == scope || relativePath.startsWith("$scope/")

private const val MAX_GLOB_MATCHES = 500
private const val MAX_SEARCH_FILES = 1_000
private const val MAX_TEXT_MATCHES = 200
private const val MAX_SNIPPET_LENGTH = 240

private const val MAX_EDITABLE_WORKSPACE_BYTES = 256 * 1024
