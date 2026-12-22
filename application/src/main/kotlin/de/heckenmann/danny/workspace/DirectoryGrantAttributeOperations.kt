/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryFileAttributes
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import java.nio.file.Path

/** Routes explicitly granted attribute operations through the same live filesystem-owner boundary. */
internal class DirectoryGrantAttributeOperations(
    private val grants: DirectoryGrantService,
) {
    /** Inspects one entry through the current owner. */
    fun stat(
        grantId: String,
        path: String,
    ): DirectoryFileAttributes = operation(grantId, write = false) { it.stat(path) }

    /** Inspects direct children only on explicit attribute-list requests. */
    fun list(
        grantId: String,
        path: String,
    ): List<DirectoryFileAttributes> = operation(grantId, write = false) { it.listAttributes(path) }

    /** Changes standard permission bits through the current read-write grant. */
    fun setPermissions(
        grantId: String,
        path: String,
        mode: String,
    ): DirectoryFileAttributes = operation(grantId, write = true) { it.setPermissions(path, mode) }

    /** Changes ownership through the current read-write grant. */
    fun setOwner(
        grantId: String,
        path: String,
        owner: String,
    ): DirectoryFileAttributes = operation(grantId, write = true) { it.setOwner(path, owner) }

    private fun <T> operation(
        grantId: String,
        write: Boolean,
        action: (ClientDirectoryFileAccess) -> T,
    ): T =
        directoryAttributeOperation {
            val grant = grants.requireGrant(grantId)
            if (write) require(grant.mode == DirectoryAccessMode.READ_WRITE) { "ACCESS_DENIED: directory is read-only" }
            val access =
                if (grant.origin == DirectoryGrantOrigin.CLIENT) {
                    grants.clientAccess(grant)
                } else {
                    val live = grants.requireServerGrant(grantId)
                    require(live == grant) { "ACCESS_DENIED: directory grant changed" }
                    LocalClientDirectoryFileAccess(Path.of(requireNotNull(live.canonicalRoot)), live.mode) {
                        runCatching { grants.requireServerGrant(grantId) == live }.getOrDefault(false)
                    }
                }
            require(access.isAvailable()) { "ACCESS_DENIED: directory owner is unavailable" }
            require(grants.requireGrant(grantId) == grant) { "ACCESS_DENIED: directory grant changed" }
            action(access)
        }
}
