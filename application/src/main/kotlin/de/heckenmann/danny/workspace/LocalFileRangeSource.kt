/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** Owner-internal best-effort revision marker; not an authorization token or a wire value. */
internal data class LocalFileRevision(
    /** Length observed on the filesystem without reading the file contents. */
    val size: Long,
    /** File modification time in the resolution supplied by the owning filesystem. */
    val modifiedAt: FileTime,
    /** Creation time, if supplied by the filesystem. */
    val createdAt: FileTime,
    /** Filesystem identity, which can be absent on some platforms. */
    val fileKey: Any?,
    /** Filesystem change time when exposed by the provider. */
    val changedAt: FileTime?,
)

internal class FileRangeSourceChanged : IOException("The source file changed during the operation")

/** Reuses the owner's existing authorized-path resolver around each bounded positional read. */
internal class LocalFileRangeSource(
    private val resolveAuthorizedPath: () -> Path,
) {
    fun openFileRead(): FileContentRead {
        val revision = stat()
        return guardFileContentRead({}) {
            object : FileContentRead {
                override val sizeBytes = revision.size

                override fun readRange(
                    offset: Long,
                    maximumBytes: Int,
                ): ByteArray = read(revision, offset, maximumBytes)

                override fun close() = Unit
            }
        }
    }

    fun stat(): LocalFileRevision = snapshot(resolveAuthorizedPath())

    fun read(
        expected: LocalFileRevision,
        offset: Long,
        length: Int,
    ): ByteArray {
        val path = resolveAuthorizedPath()
        verifySameRevision(path, expected)
        return FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
            if (channel.size() != expected.size) throw FileRangeSourceChanged()
            val bytes = readBoundedFileRange(channel, offset, length)
            if (resolveAuthorizedPath() != path || channel.size() != expected.size) throw FileRangeSourceChanged()
            verifySameRevision(path, expected)
            bytes
        }
    }

    private fun verifySameRevision(
        path: Path,
        expected: LocalFileRevision,
    ) {
        if (snapshot(path) != expected) throw FileRangeSourceChanged()
    }

    private fun snapshot(path: Path): LocalFileRevision {
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        require(attributes.isRegularFile) { "File range source must be a regular file" }
        return LocalFileRevision(
            attributes.size(),
            attributes.lastModifiedTime(),
            attributes.creationTime(),
            attributes.fileKey(),
            readWorkspaceChangeTime(path),
        )
    }
}
