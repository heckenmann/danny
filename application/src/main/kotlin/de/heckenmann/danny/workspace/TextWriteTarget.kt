/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

private const val WRITE_LOCK_STRIPES = 64
private val writeLocks = Array(WRITE_LOCK_STRIPES) { Any() }

/** Serializes Danny text mutations using an authorized, canonical parent and a bounded lock table. */
internal class TextWriteTarget(
    private val authorize: () -> Path,
) {
    /** Resolves and revalidates the target while rejecting final-component symbolic links. */
    fun resolve(): Path {
        val candidate = authorize()
        require(candidate.isAbsolute) { "Expected an authorized absolute destination" }
        val parent = requireNotNull(candidate.parent) { "A directory root cannot be replaced" }.toRealPath()
        require(Files.isDirectory(parent, NOFOLLOW_LINKS)) { "Invalid destination directory" }
        val target = parent.resolve(candidate.fileName)
        require(!Files.isSymbolicLink(target)) { "ACCESS_DENIED: symbolic link destination" }
        return target
    }

    /** Coordinates Danny's own writers and rechecks authorization after waiting for the lock. */
    fun <T> withWriteLock(operation: (Path) -> T): T {
        val target = resolve()
        val lock = writeLocks[Math.floorMod(target.hashCode(), WRITE_LOCK_STRIPES)]
        return synchronized(lock) {
            require(resolve() == target) { "WRITE_CONFLICT: document location changed" }
            operation(target)
        }
    }
}
