/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Explicit desktop RPC arguments for DesktopDirectoryChildren. */
@Serializable
data class DesktopDirectoryChildren(
    /** Opaque selection issued for the directory whose children are requested. */
    val selectionId: String,
    /** Continuation token from the previous page, or null for the first page. */
    val pageToken: String?,
)

/** Explicit desktop RPC arguments for DesktopServerGrant. */
@Serializable
data class DesktopServerGrant(
    /** Opaque server-side directory selection being granted. */
    val selectionId: String,
    /** User-facing label for the new server grant. */
    val displayName: String,
    /** Read-only or read-write permission requested for the directory. */
    val mode: DirectoryAccessMode,
)

/** Explicit desktop RPC arguments for DesktopClientGrant. */
@Serializable
data class DesktopClientGrant(
    /** Registration supplied by the client that owns the selected directory. */
    val registration: ClientDirectoryCapabilityRegistration,
    /** User-facing label for the new client grant. */
    val displayName: String,
    /** Read-only or read-write permission requested for the client directory. */
    val mode: DirectoryAccessMode,
)

/** Explicit desktop RPC arguments for DesktopUpdateGrant. */
@Serializable
data class DesktopUpdateGrant(
    /** Persistent identifier of the grant being updated. */
    val id: String,
    /** Replacement label to show in the grant list. */
    val displayName: String,
    /** Replacement permission for the existing grant; does not change its root. */
    val mode: DirectoryAccessMode,
)

/** Explicit desktop RPC arguments for DesktopPrepareGrant. */
@Serializable
data class DesktopPrepareGrant(
    /** Local path selected by the user for preparation on the owning client. */
    val absolutePath: String,
    /** Access mode to register for the selected local root. */
    val mode: DirectoryAccessMode,
)

/** Explicit desktop RPC arguments for DesktopReactivateGrant. */
@Serializable
data class DesktopReactivateGrant(
    /** Existing grant to reconnect to a fresh client capability. */
    val grantId: String,
    /** Local path to revalidate on the owning client. */
    val absolutePath: String,
    /** Access mode for the reactivated capability. */
    val mode: DirectoryAccessMode,
)
