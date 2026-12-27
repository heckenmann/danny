/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.DirectoryGrantView
import de.heckenmann.danny.workspace.DirectoryGrant
import de.heckenmann.danny.workspace.DirectoryGrantService
import org.springframework.stereotype.Component

/** Spring protocol adapter for direct-user directory grant management. */
@Component
class SpringDirectoryGrantAdministrationPort(
    private val grants: DirectoryGrantService,
) : DirectoryGrantAdministrationPort {
    override fun listGrants(): List<DirectoryGrantView> = grants.listGrants().map(::view)

    override fun addClientGrant(
        registration: ClientDirectoryCapabilityRegistration,
        displayName: String,
        mode: DirectoryAccessMode,
    ): DirectoryGrantView = view(grants.addClientGrant(registration, displayName, mode))

    override fun reactivateClientGrant(registration: ClientDirectoryCapabilityRegistration): DirectoryGrantView =
        view(grants.reactivateClientGrant(registration))

    override fun updateGrant(
        id: String,
        displayName: String,
        mode: DirectoryAccessMode,
    ): DirectoryGrantView = view(grants.updateGrant(id, displayName, mode))

    override fun removeGrant(id: String): Boolean = grants.removeGrant(id)

    private fun view(grant: DirectoryGrant): DirectoryGrantView =
        DirectoryGrantView(
            grant.id,
            grant.displayName,
            grant.origin,
            if (grant.origin == DirectoryGrantOrigin.CLIENT) {
                "This desktop client"
            } else {
                "Application server"
            },
            grant.mode,
            grant.canonicalRoot.takeIf { grant.origin == DirectoryGrantOrigin.SERVER },
            grants.isAvailable(grant),
            if (grants.isAvailable(grant)) null else "The directory is unavailable from its filesystem owner.",
        )
}
