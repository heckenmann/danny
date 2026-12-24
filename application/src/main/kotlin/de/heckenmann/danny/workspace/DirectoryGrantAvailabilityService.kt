/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import org.springframework.stereotype.Service

/** Checks current owner availability without exposing grant roots to callers. */
@Service
class DirectoryGrantAvailabilityService(
    private val clientCapabilities: ClientDirectoryCapabilityRegistry,
    private val protectedDirectories: DannyProtectedDirectoryPolicy,
) {
    private val pathPolicy = DirectoryGrantPathPolicy()

    /** Returns whether the server or owning client can still access the grant root. */
    fun isAvailable(
        grant: DirectoryGrant,
        clientAccess: (DirectoryGrant) -> ClientDirectoryFileAccess,
    ): Boolean =
        when (grant.origin) {
            DirectoryGrantOrigin.SERVER ->
                grant.canonicalRoot?.let { runCatching { pathPolicy.inspectServerDirectory(it, protectedDirectories) }.isSuccess } == true
            DirectoryGrantOrigin.CLIENT -> clientGrantIsAvailable(grant, clientAccess)
        }

    private fun clientGrantIsAvailable(
        grant: DirectoryGrant,
        clientAccess: (DirectoryGrant) -> ClientDirectoryFileAccess,
    ): Boolean {
        val localRoot = grant.canonicalRoot ?: return grant.ownerClientId?.let { clientCapabilities.isAvailable(grant.id, it) } == true
        return runCatching { clientAccess(grant).isAvailable() }.getOrDefault(false)
    }
}
