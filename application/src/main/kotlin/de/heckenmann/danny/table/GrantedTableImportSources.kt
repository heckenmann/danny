/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.workspace.ClientDirectoryCapabilityRegistry
import de.heckenmann.danny.workspace.DirectoryGrantService
import de.heckenmann.danny.workspace.readCompleteBytes
import org.springframework.stereotype.Component

/** Pins the desktop-visible grant while using its existing owner-aware range read for each lease check. */
@Component
internal class GrantedTableImportSources(
    private val grants: DirectoryGrantService,
    private val capabilities: ClientDirectoryCapabilityRegistry,
    private val imports: NativeTableImports,
) {
    fun open(
        owner: String,
        grantId: String,
        relativePath: String,
    ): String {
        val grant = grants.requireGrant(grantId)
        require(grant.origin == DirectoryGrantOrigin.SERVER || grant.ownerClientId == capabilities.desktopClientId) {
            "ACCESS_DENIED: directory belongs to another client"
        }
        return imports.previewSource(owner) {
            require(grants.requireGrant(grantId) == grant) { "Directory grant changed during the import" }
            val bytes =
                grants.openFileRead(grantId, relativePath).use {
                    it.readCompleteBytes(TableDocumentCodec.MAX_BYTES.toLong())
                }
            require(grants.requireGrant(grantId) == grant) { "Directory grant changed during the import" }
            bytes
        }
    }
}
