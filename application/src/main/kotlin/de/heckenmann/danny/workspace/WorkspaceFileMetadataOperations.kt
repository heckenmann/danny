/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.UUID
import kotlin.io.path.name

/** Build one stable metadata observation, hashing and detecting content on the same bounded stream. */
internal fun observeWorkspaceFile(
    root: Path,
    relativePath: String,
    previous: WorkspaceFileRecord?,
    mimeDetector: WorkspaceMimeTypeDetector,
    checkedAttributes: BasicFileAttributes,
): WorkspaceFileObservation? {
    val path = WorkspaceFilePaths.resolveManagedPath(relativePath, root)
    if (WorkspaceFilePaths.relativePath(path, root.toRealPath()) != relativePath) return null
    val before = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    if (!checkedAttributes.sameWorkspaceFileVersion(before)) return null
    val content = readObservedContent(path, before.size(), mimeDetector) ?: return null
    val after = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    if (WorkspaceFilePaths.resolveManagedPath(relativePath, root) != path || !before.sameWorkspaceFileVersion(after)) return null
    val now = Instant.now()
    val unchanged = previous?.takeIf { it.sha256 == content.hash }
    val record =
        WorkspaceFileRecord(
            id = previous?.id ?: UUID.randomUUID().toString(),
            relativePath = relativePath,
            originalName = previous?.originalName ?: WorkspaceFilePaths.safeFileName(path.name),
            mimeType = unchanged?.mimeType ?: content.mimeType,
            sizeBytes = after.size(),
            sha256 = content.hash,
            extractedText = unchanged?.extractedText,
            importedAt = previous?.importedAt ?: now,
            updatedAt = now,
        )
    return WorkspaceFileObservation(record, after)
}

private fun readObservedContent(
    path: Path,
    size: Long,
    mimeDetector: WorkspaceMimeTypeDetector,
): ObservedContent? {
    val digest = MessageDigest.getInstance("SHA-256")
    val mime =
        Files.newInputStream(path, READ, NOFOLLOW_LINKS).use { input ->
            val prefix = input.readNBytes(minOf(size, 1024L * 1024).toInt())
            digest.update(prefix)
            val buffer = ByteArray(64 * 1024)
            var remaining = size - prefix.size
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (read < 0) return null
                digest.update(buffer, 0, read)
                remaining -= read
            }
            if (input.read() != -1) return null
            mimeDetector.detect(prefix)
        }
    return ObservedContent(HexFormat.of().formatHex(digest.digest()), mime)
}

private class ObservedContent(
    val hash: String,
    val mimeType: String,
)

/** The content and the filesystem attributes observed together before persistence. */
internal class WorkspaceFileObservation(
    val record: WorkspaceFileRecord,
    val attributes: BasicFileAttributes,
)

internal fun BasicFileAttributes.sameWorkspaceFileVersion(other: BasicFileAttributes): Boolean =
    other.isRegularFile &&
        fileKey() == other.fileKey() &&
        size() == other.size() &&
        creationTime() == other.creationTime() &&
        lastModifiedTime() == other.lastModifiedTime()
