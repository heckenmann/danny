/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.HexFormat

private const val MAX_REPLACEMENT_ENTRIES = 10_000

/** Computes a stable, bounded revision for a managed directory without following links. */
internal object WorkspaceDirectoryReplacementRevisionReader {
    fun read(
        root: Path,
        directory: Path,
    ): WorkspaceDirectoryReplacementRevision {
        val canonicalRoot = root.toRealPath()
        val canonicalDirectory = directory.toRealPath()
        require(canonicalDirectory.startsWith(canonicalRoot) && canonicalDirectory != canonicalRoot) {
            "Invalid workspace replacement directory"
        }
        require(Files.isDirectory(canonicalDirectory, NOFOLLOW_LINKS)) { "Invalid workspace replacement directory" }

        val entries =
            Files.walk(canonicalDirectory).use { paths ->
                paths.limit(MAX_REPLACEMENT_ENTRIES.toLong() + 1).toList()
            }
        require(entries.size <= MAX_REPLACEMENT_ENTRIES) { "Workspace directory contains too many entries" }

        val digest = MessageDigest.getInstance("SHA-256")
        entries.sortedBy { canonicalDirectory.relativize(it).toString().replace('\\', '/') }.forEach { entry ->
            checkLocalCopyCancellation()
            val before = Files.readAttributes(entry, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            require(before.isDirectory || before.isRegularFile) { "Workspace directory contains an unsupported entry" }
            require(entry.toRealPath() == entry) { "Workspace directory contains an aliased entry" }
            val relative = canonicalDirectory.relativize(entry).toString().replace('\\', '/')
            digest.update((if (before.isDirectory) 1 else 2).toByte())
            digest.update(relative.toByteArray(UTF_8))
            digest.update(0.toByte())
            if (before.isRegularFile) {
                digest.update(before.size().toString().toByteArray(UTF_8))
                digest.update(0.toByte())
                digest.update(WorkspaceFilePaths.sha256(entry, cancellable = true, noFollowLinks = true).toByteArray(UTF_8))
                val after = Files.readAttributes(entry, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                require(before.size() == after.size() && before.lastModifiedTime() == after.lastModifiedTime()) {
                    "Workspace directory changed while checking its revision"
                }
            }
        }
        val relativeDirectory = canonicalRoot.relativize(canonicalDirectory).joinToString("/")
        return WorkspaceDirectoryReplacementRevision(relativeDirectory, HexFormat.of().formatHex(digest.digest()))
    }
}
