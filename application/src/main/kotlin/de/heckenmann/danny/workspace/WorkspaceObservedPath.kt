/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Internal temporary downloads/transfers must never become ordinary managed metadata. */
internal fun isWorkspaceTransferPartial(path: Path): Boolean = path.fileName.toString().matches(transferPartialName)

private val transferPartialName = Regex("""\.danny-(download|transfer)-[0-9]+\.part""")

/** Match legacy records written with native path separators without assigning another file ID. */
internal fun WorkspaceFileStore.recordAtWorkspacePath(relativePath: String): WorkspaceFileRecord? =
    getWorkspaceFileByPath(relativePath) ?: relativePath
        .replace('/', '\\')
        .takeIf { it != relativePath }
        ?.let(::getWorkspaceFileByPath)

/**
 * Return attributes only for a regular file reached through direct directories.
 * Absence and non-regular paths return null; inaccessible paths propagate an error.
 */
internal fun readDirectWorkspaceAttributes(
    root: Path,
    relativePath: String,
    rejectInvalid: Boolean = false,
): BasicFileAttributes? {
    val relative = Path.of(relativePath)
    require(!relative.isAbsolute && relative.none { it.toString() in setOf(".", "..") })
    var candidate = root
    for ((index, segment) in relative.withIndex()) {
        candidate = candidate.resolve(segment)
        val attributes =
            try {
                Files.readAttributes(candidate, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                return null
            }
        if (index == relative.nameCount - 1) {
            if (attributes.isRegularFile && !isWorkspaceTransferPartial(candidate)) return attributes
            return rejectUnsupportedPath(rejectInvalid)
        }
        if (!attributes.isDirectory) return rejectUnsupportedPath(rejectInvalid)
    }
    return null
}

private fun rejectUnsupportedPath(rejectInvalid: Boolean): Nothing? {
    require(
        !rejectInvalid,
    ) { "Workspace file must be a regular file reached through direct directories, not a link or unfinished transfer" }
    return null
}
