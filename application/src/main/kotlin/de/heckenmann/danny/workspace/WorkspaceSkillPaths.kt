/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/** Shared workspace layout for the catalog and its terminal mask. */
internal object WorkspaceSkillPaths {
    const val SKILLS = "skills"
    const val REVISIONS = ".revisions"
    const val RELATIVE_REVISIONS = "$SKILLS/$REVISIONS"

    /** Ensures both components exist as real directories before a write or workspace mount. */
    fun ensureRevisions(workspace: Path): Path {
        val root = workspace.toRealPath()
        val skills = root.resolve(SKILLS)
        ensureDirectory(skills)
        return skills.resolve(REVISIONS).also(::ensureDirectory)
    }

    private fun ensureDirectory(path: Path) {
        try {
            if (Files.getFileStore(requireNotNull(path.parent)).supportsFileAttributeView("posix")) {
                Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
            } else {
                Files.createDirectory(path)
            }
        } catch (_: FileAlreadyExistsException) {
            require(Files.isDirectory(path, NOFOLLOW_LINKS) && path.toRealPath() == path) {
                "Managed skill storage is not a direct directory."
            }
        }
    }
}
