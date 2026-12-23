/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Permission assigned to one explicitly approved directory root. */
enum class DirectoryAccessMode { READ_ONLY, READ_WRITE }

/** Filesystem owner for a directory grant. */
enum class DirectoryGrantOrigin { SERVER, CLIENT }

/** User-facing directory grant state returned through the protocol boundary. */
@Serializable
data class DirectoryGrantView(
    /** Persistent identifier used to update or revoke the grant. */
    val id: String,
    /** Label shown to the user in the grants list. */
    val displayName: String,
    /** Whether the filesystem root belongs to the server or the client. */
    val origin: DirectoryGrantOrigin,
    /** Display label identifying the filesystem owner. */
    val ownerLabel: String,
    /** Read-only or read-write permission assigned to the root. */
    val mode: DirectoryAccessMode,
    /** Displayable location when the protocol can expose one. */
    val location: String?,
    /** Whether the grant's root can currently be used. */
    val available: Boolean,
    /** Optional explanation when access cannot currently be used. */
    val diagnostic: String?,
)

/**
 * Direct-user-only management boundary for additional filesystem directory grants.
 *
 * This port is deliberately not part of the model tool surface. Only an authenticated
 * presentation client may offer explicit user actions that call its mutating operations.
 */
interface DirectoryGrantAdministrationPort {
    /** Lists persisted grants and refreshes their safe availability state. */
    fun listGrants(): List<DirectoryGrantView>

    /** Persists a capability that was registered by the filesystem-owning desktop client. */
    fun addClientGrant(
        registration: ClientDirectoryCapabilityRegistration,
        displayName: String,
        mode: DirectoryAccessMode,
    ): DirectoryGrantView

    /** Reattaches a newly negotiated client capability to its existing grant. */
    fun reactivateClientGrant(registration: ClientDirectoryCapabilityRegistration): DirectoryGrantView

    /** Updates user-controlled grant metadata without changing its root or origin. */
    fun updateGrant(
        id: String,
        displayName: String,
        mode: DirectoryAccessMode,
    ): DirectoryGrantView

    /** Immediately revokes a grant. The UI must confirm this destructive action first. */
    fun removeGrant(id: String): Boolean
}
