/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** Deletes an already authorized server entry without following symbolic links during traversal. */
internal fun deleteAuthorizedServerEntry(
    target: Path,
    recursive: Boolean,
) {
    if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
        require(recursive || Files.list(target).use { !it.findAny().isPresent }) { "Directory is not empty" }
        if (recursive) {
            Files.walk(target).use { paths -> paths.sorted(java.util.Comparator.reverseOrder()).forEach(Files::delete) }
        } else {
            Files.delete(target)
        }
    } else {
        Files.delete(target)
    }
}
