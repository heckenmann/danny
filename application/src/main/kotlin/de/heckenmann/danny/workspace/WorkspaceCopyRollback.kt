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
import java.nio.file.attribute.BasicFileAttributes

/** Only a verified, unchanged copy may re-enter the staging paths scheduled for deletion. */
internal class WorkspaceCopyRollback(
    plan: WorkspaceDirectoryTransferPlan,
    private val payload: Path,
    copies: List<WorkspaceFileRecord>,
) {
    private val target = plan.target
    private val staged =
        plan.entries.associate { source ->
            checkLocalCopyCancellation()
            val relative = plan.source.relativize(source)
            relative to Files.readAttributes(payload.resolve(relative), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        }
    private val digests = copies.associate { target.relativize(plan.root.resolve(it.relativePath)) to it.sha256 }

    /** Claim privately before inspecting. A changed tree is never moved back into the cleanup list. */
    fun reclaim(restoringOriginal: Boolean) {
        val recovery = payload.resolveSibling("recovery")
        Files.move(target, recovery)
        val unchanged =
            try {
                matchesStagedCopy(recovery)
            } catch (_: Exception) {
                // Unreadable, changed or cancelled: preserve the entire tree.
                false
            }
        if (unchanged) {
            Files.move(recovery, payload)
        } else if (!restoringOriginal) {
            // If another writer already reclaimed the name, leave recovery in the private directory.
            Files.move(recovery, target)
        }
    }

    private fun matchesStagedCopy(recovery: Path): Boolean {
        var count = 0
        Files.walk(recovery).use { paths ->
            for (entry in paths) {
                val relative = recovery.relativize(entry)
                val before = staged[relative] ?: return false
                val now = Files.readAttributes(entry, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (before.fileKey() != now.fileKey() || before.isDirectory != now.isDirectory) return false
                if (!now.isDirectory) {
                    if (!now.isRegularFile ||
                        before.size() != now.size() ||
                        before.lastModifiedTime() != now.lastModifiedTime()
                    ) {
                        return false
                    }
                    // Only the failure path needs to re-read bytes; timestamps alone can have coarse resolution.
                    val digest = WorkspaceFilePaths.sha256(entry, cancellable = true, noFollowLinks = true)
                    if (digests[relative] != digest) return false
                }
                count++
            }
        }
        return count == staged.size
    }
}
