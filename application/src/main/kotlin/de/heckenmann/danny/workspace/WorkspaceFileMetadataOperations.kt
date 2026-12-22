/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import kotlin.io.path.fileSize
import kotlin.io.path.name

/** Builds persisted metadata for files discovered during workspace synchronization. */
internal fun recordForExistingFile(
    path: Path,
    originalName: String = path.name,
    workspaceRoot: Path,
    mimeDetector: WorkspaceMimeTypeDetector,
): WorkspaceFileRecord {
    val now = Instant.now()
    return WorkspaceFileRecord(
        id = UUID.randomUUID().toString(),
        relativePath = WorkspaceFilePaths.relativePath(path, workspaceRoot),
        originalName = WorkspaceFilePaths.safeFileName(originalName),
        mimeType = mimeDetector.detect(path),
        sizeBytes = path.fileSize(),
        sha256 = WorkspaceFilePaths.sha256(path),
        extractedText = null,
        importedAt = now,
        updatedAt = now,
    )
}

/** Reads a canonical record first, then an older Windows record with native path separators. */
internal fun WorkspaceFileStore.findByWorkspacePath(relativePath: String): WorkspaceFileRecord? {
    val canonical = WorkspaceFilePaths.normalizeRelativePath(relativePath)
    return getWorkspaceFileByPath(canonical) ?: if (File.separatorChar == '\\' && '/' in canonical) {
        getWorkspaceFileByPath(canonical.replace('/', File.separatorChar))
    } else {
        null
    }
}
