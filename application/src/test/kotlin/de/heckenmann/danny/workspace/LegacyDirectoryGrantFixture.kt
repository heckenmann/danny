/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantStore
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

/** Seeds a pre-upgrade record without reviving server-side grant creation. */
internal fun DirectoryGrantStore.seedLegacyServerGrant(
    root: Path,
    displayName: String,
    mode: DirectoryAccessMode,
): DirectoryGrant {
    val now = Instant.now()
    return DirectoryGrant(
        id = "grant-${UUID.randomUUID()}",
        displayName = displayName,
        canonicalRoot = root.toRealPath().toString(),
        origin = DirectoryGrantOrigin.SERVER,
        mode = mode,
        ownerClientId = null,
        createdAt = now,
        updatedAt = now,
    ).also { saveDirectoryGrant(it.toRecord()) }
}
