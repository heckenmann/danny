/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.UUID
import kotlin.io.path.name

/** Observes file identity and size without claiming that its content metadata is current. */
internal fun observeWorkspaceFileWithoutContent(
    root: Path,
    relative: String,
    previous: WorkspaceFileRecord?,
    checked: BasicFileAttributes,
    changeTime: FileTime?,
): WorkspaceFileRecord? {
    val path = WorkspaceFilePaths.resolveManagedPath(relative, root)
    val after = readDirectWorkspaceAttributes(root, relative) ?: return null
    if (!checked.sameWorkspaceFileVersion(after) || readWorkspaceChangeTime(path) != changeTime) return null
    val now = Instant.now()
    return WorkspaceFileRecord(
        id = previous?.id ?: UUID.randomUUID().toString(),
        relativePath = relative,
        originalName = previous?.originalName ?: WorkspaceFilePaths.safeFileName(path.name),
        mimeType = "application/octet-stream",
        sizeBytes = after.size(),
        sha256 = null,
        extractedText = null,
        importedAt = previous?.importedAt ?: now,
        updatedAt = now,
    )
}
