/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Opaque registration emitted by the filesystem-owning desktop client. */
@Serializable
data class ClientDirectoryCapabilityRegistration(
    /** Grant identifier associated with the registered local root. */
    val grantId: String,
    /** Identifier of the desktop client that owns the filesystem access. */
    val clientId: String,
    /** Opaque handle for the registered access, not a filesystem path. */
    val capabilityId: String,
)

/** Safe metadata for one file or directory owned by a connected client. */
@Serializable
data class ClientDirectoryEntry(
    /** Entry path relative to the granted client directory. */
    val path: String,
    /** Whether this entry is a directory rather than a file. */
    val directory: Boolean,
    /** Byte size when the client reports one for the entry. */
    val sizeBytes: Long?,
)

/** One bounded text-search match returned by a connected client. */
@Serializable
data class ClientDirectoryMatch(
    /** Matched file path relative to the granted client directory. */
    val path: String,
    /** Line number of the match in the file. */
    val line: Int,
    /** Bounded excerpt of text around the match. */
    val snippet: String,
)

/**
 * Filesystem operations supplied by the exact desktop client that owns a directory capability.
 * Reads transfer data only as a response to an explicit authorized server operation; registering
 * a capability does not enumerate or transfer directory contents.
 *
 * The server selects this capability only by opaque identifiers. The implementation owns path
 * canonicalization and must never accept a host path from the server.
 */
interface ClientDirectoryFileAccess {
    /** Returns whether the capability remains available on its filesystem owner. */
    fun isAvailable(): Boolean

    /** Lists an authorized client-relative directory. */
    fun list(relativePath: String): List<ClientDirectoryEntry>

    /** Reads ownership and standard permissions for a single client-relative entry. */
    fun stat(relativePath: String): DirectoryFileAttributes = error("UNSUPPORTED: directory attributes are unavailable")

    /** Reads attributes for the bounded direct children of an authorized directory. */
    fun listAttributes(relativePath: String): List<DirectoryFileAttributes> = error("UNSUPPORTED: directory attributes are unavailable")

    /** Changes standard permission bits of one entry in a read-write grant. */
    fun setPermissions(
        relativePath: String,
        mode: String,
    ): DirectoryFileAttributes = error("UNSUPPORTED: permission changes are unavailable")

    /** Changes the filesystem owner of one entry in a read-write grant. */
    fun setOwner(
        relativePath: String,
        owner: String,
    ): DirectoryFileAttributes = error("UNSUPPORTED: ownership changes are unavailable")

    /** Reads bounded UTF-8 text from an authorized client-relative file. */
    fun readText(relativePath: String): String

    /** Reads at most [maximumBytes] from an authorized client-relative binary file. */
    fun readBytes(
        relativePath: String,
        maximumBytes: Long,
    ): ByteArray

    /** Opens the current revision of one authorized client-relative file, without transferring it. */
    fun openFileRead(relativePath: String): FileContentRead = throw UnsupportedOperationException("Client range reads are unavailable")

    /** Searches bounded UTF-8 files beneath the client-owned root. */
    fun search(
        query: String,
        path: String,
    ): List<ClientDirectoryMatch>

    /** Finds regular files below [path] whose root-relative path matches [pattern]. */
    fun glob(
        path: String,
        pattern: String,
    ): List<ClientDirectoryEntry>

    /** Writes bounded UTF-8 text beneath a read-write client-owned root. */
    fun writeText(
        relativePath: String,
        content: String,
    ): String

    /** Publishes text after the filesystem owner checks the explicit destination precondition. */
    fun publishText(
        relativePath: String,
        content: String,
        intent: TextFileWriteIntent,
    ): String = throw UnsupportedOperationException("Conditional client text writes are unavailable")

    /** Creates a client-relative directory after capability-side authorization. */
    fun createDirectory(relativePath: String): String

    /** Deletes a client-relative file or directory after capability-side authorization. */
    fun delete(
        relativePath: String,
        recursive: Boolean,
    )
}

/** Client-local adapter that prepares a grant after the user picked a local directory. */
interface ClientDirectoryGrantAdministrationPort {
    /** Registers a locally canonicalized directory and returns no host path to the server. */
    fun prepareDirectoryGrant(
        absolutePath: String,
        mode: DirectoryAccessMode,
    ): ClientDirectoryCapabilityRegistration

    /** Revalidates a prior client-owned grant and registers a fresh session capability. */
    fun reactivateDirectoryGrant(
        grantId: String,
        absolutePath: String,
        mode: DirectoryAccessMode,
    ): ClientDirectoryCapabilityRegistration

    /** Revokes a client-local root after its server grant was removed. */
    fun revokeDirectoryGrant(grantId: String)
}
