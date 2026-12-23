/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.FileContentRead
import java.nio.file.Path

/** Opens a range on the current owner without introducing another filesystem path policy. */
internal class DirectoryGrantRangeReadOperations(
    private val requireGrant: (String) -> DirectoryGrant,
    private val authorizeServerRead: (String, String) -> Path,
    private val clientAccess: (DirectoryGrant) -> ClientDirectoryFileAccess,
    private val clientCapabilities: ClientDirectoryCapabilityRegistry,
) {
    /** Opens one read using the file owner's range implementation and the live grant. */
    fun openFileRead(
        grantId: String,
        relativePath: String,
    ): FileContentRead {
        val grant = requireGrant(grantId)
        if (grant.origin == DirectoryGrantOrigin.SERVER) {
            return LocalFileRangeSource { authorizeServerRead(grantId, relativePath) }.openFileRead()
        }
        return guardFileContentRead(
            authorize = { require(requireGrant(grantId) == grant) { "Directory grant changed during the read" } },
            open = {
                if (grant.canonicalRoot == null) {
                    clientCapabilities.openFileRead(grantId, requireNotNull(grant.ownerClientId), relativePath)
                } else {
                    clientAccess(grant).openFileRead(relativePath)
                }
            },
        )
    }
}

/** Returns the authorized file name relative to its live grant. */
internal fun grantRelative(
    grant: DirectoryGrant,
    path: Path,
): String =
    Path
        .of(requireNotNull(grant.canonicalRoot))
        .toRealPath()
        .relativize(path.toRealPath())
        .toString()
        .replace('\\', '/')
