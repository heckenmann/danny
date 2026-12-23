/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.agent.tools.api.ManagedDirectoryScope
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.io.InterruptedIOException
import kotlin.io.path.extension

/** Searches workspace metadata, streamed text, and bounded PDF content. */
fun WorkspaceFileService.searchFiles(
    query: String,
    mimeType: String? = null,
    path: String = "",
): WorkspaceSearchResult {
    val normalized = query.trim().lowercase()
    require(normalized.isNotBlank()) { "Search query must not be blank" }
    require(normalized.length <= MAX_WORKSPACE_SEARCH_QUERY_CHARS) { "Workspace search query is too long" }
    val scope = ManagedDirectoryScope.parse(path)
    val scopedFiles = listFiles().filter { scope.contains(it.relativePath) }
    val matches =
        scopedFiles
            .asSequence()
            .filter { mimeType == null || it.mimeType.equals(mimeType, ignoreCase = true) }
            .mapNotNull { searchRecord(it, normalized) }
            .take(MAX_SEARCH_RESULTS)
            .toList()
    return WorkspaceSearchResult(query = query, matches = matches, incompleteMetadata = scopedFiles.any { it.sha256 == null })
}

internal fun WorkspaceFileService.searchRecord(
    record: WorkspaceFileRecord,
    query: String,
): WorkspaceSearchMatch? {
    val metadataHaystack =
        listOfNotNull(record.relativePath, record.originalName, record.mimeType.takeIf { record.sha256 != null }, record.sha256)
            .joinToString("\n")
            .lowercase()
    if (metadataHaystack.contains(query)) {
        return WorkspaceSearchMatch(record, "metadata", record.relativePath)
    }
    val path = runCatching { resolveManagedPath(record.relativePath) }.getOrNull() ?: return null
    val excerpt =
        try {
            when {
                record.mimeType == "application/pdf" || (record.sha256 == null && path.extension.equals("pdf", ignoreCase = true)) -> {
                    val text = extractPdfText(record).text
                    val index = text.lowercase().indexOf(query)
                    if (index < 0) null else text.snippet(index)
                }
                record.mimeType.startsWith("text/") || path.extension.lowercase() in WorkspaceFilePaths.TEXT_EXTENSIONS ->
                    rangeSource(record.id).openFileRead().use { it.findTextExcerpt(query) }
                else -> null
            }
        } catch (cancelled: InterruptedIOException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    return excerpt?.let { WorkspaceSearchMatch(record, "content", it) }
}

private const val MAX_SEARCH_RESULTS = 50
