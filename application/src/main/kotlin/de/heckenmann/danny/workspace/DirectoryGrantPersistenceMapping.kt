/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantRecord
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantOrigin

/** Converts a persisted grant to its authorization model. */
internal fun DirectoryGrantRecord.toDomain() =
    DirectoryGrant(
        id,
        displayName,
        canonicalRoot,
        DirectoryGrantOrigin.valueOf(origin),
        DirectoryAccessMode.valueOf(mode),
        ownerClientId,
        createdAt,
        updatedAt,
    )

/** Converts a grant to the record stored by the database. */
internal fun DirectoryGrant.toRecord() =
    DirectoryGrantRecord(id, displayName, canonicalRoot, origin.name, mode.name, ownerClientId, createdAt, updatedAt)
