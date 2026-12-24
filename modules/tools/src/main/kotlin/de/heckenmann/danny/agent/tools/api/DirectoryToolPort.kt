/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

/** Model-safe projection of a persisted directory grant. */
data class ToolDirectoryGrant(
    /** Grant identifier the model supplies when addressing this root. */
    val id: String,
    /** User-assigned label that identifies the shared directory. */
    val displayName: String,
    /** Whether the filesystem root is owned by the client or server. */
    val origin: String,
    /** Access mode granted for operations beneath the root. */
    val mode: String,
    /** Whether the root is currently available to operations. */
    val available: Boolean,
)

/** Model-safe projection of an entry beneath a grant. */
data class ToolDirectoryEntry(
    /** Path of the entry relative to the granted root. */
    val path: String,
    /** Whether the result describes a directory. */
    val directory: Boolean,
    /** Reported file size, when available. */
    val sizeBytes: Long?,
)

/** Model-safe text-search match beneath a grant. */
data class ToolDirectoryMatch(
    /** Path of the matching file relative to the granted root. */
    val path: String,
    /** Number of the line where the match was found. */
    val line: Int,
    /** Bounded excerpt containing the search match. */
    val snippet: String,
)

/** Content-derived MIME information for a file beneath a grant. */
data class ToolDirectoryMimeType(
    /** Media type inferred from the file contents. */
    val detectedMimeType: String,
    /** Number of bytes inspected to infer the media type. */
    val inspectedBytes: Int,
)

/** Operations available to the directory grant tool. */
interface DirectoryToolPort {
    /** Lists safe grant metadata without native paths. */
    fun listGrants(): List<ToolDirectoryGrant>

    /** Lists entries under one grant-relative directory. */
    fun list(
        grantId: String,
        path: String,
    ): List<ToolDirectoryEntry>

    /** Reads ownership and standard permissions for one grant-relative entry. */
    fun stat(
        grantId: String,
        path: String,
    ): ToolDirectoryAttributes = error("UNSUPPORTED: directory attributes are unavailable")

    /** Reads attributes only when explicitly requested for a bounded listing. */
    fun listAttributes(
        grantId: String,
        path: String,
    ): List<ToolDirectoryAttributes> = error("UNSUPPORTED: directory attributes are unavailable")

    /** Changes the standard permission bits of exactly one entry in a read-write grant. */
    fun setPermissions(
        grantId: String,
        path: String,
        mode: String,
    ): ToolDirectoryAttributes = error("UNSUPPORTED: permission changes are unavailable")

    /** Changes the owner of exactly one entry in a read-write grant. */
    fun setOwner(
        grantId: String,
        path: String,
        owner: String,
    ): ToolDirectoryAttributes = error("UNSUPPORTED: ownership changes are unavailable")

    /** Reads one bounded grant-relative text file. */
    fun readText(
        grantId: String,
        path: String,
    ): String

    /** Detects a MIME type from bounded content through the filesystem owner's capability. */
    fun detectMimeType(
        grantId: String,
        path: String,
    ): ToolDirectoryMimeType

    /** Searches bounded grant contents. */
    fun search(
        grantId: String,
        query: String,
        path: String,
    ): List<ToolDirectoryMatch>

    /** Finds regular files below [path] whose root-relative path matches [pattern]. */
    fun glob(
        grantId: String,
        path: String,
        pattern: String,
    ): List<ToolDirectoryEntry>

    /** Reads complete editable text and its matching revision through the selected grant. */
    fun readEditableText(
        grantId: String,
        path: String,
    ): ToolEditableText = throw UnsupportedOperationException("Editable granted text is unavailable")

    /** Publishes text through the grant's owning filesystem. */
    fun publishText(
        grantId: String,
        path: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): String = throw UnsupportedOperationException("Conditional granted text writes are unavailable")

    /** Writes one bounded text file when the grant is read-write. */
    fun writeText(
        grantId: String,
        path: String,
        content: String,
    ): String

    /** Replaces one exact occurrence of [oldText] in a grant-relative text file. */
    fun editText(
        grantId: String,
        path: String,
        oldText: String,
        newText: String,
    ): String

    /** Creates a grant-relative directory. */
    fun createDirectory(
        grantId: String,
        path: String,
    ): String

    /** Deletes a grant-relative file or directory. */
    fun delete(
        grantId: String,
        path: String,
        recursive: Boolean,
    )

    /** Copies one regular file between explicitly granted directory roots. */
    fun copy(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String

    /** Moves one regular file between explicitly granted directory roots after verifying the copy. */
    fun move(
        sourceGrantId: String,
        sourcePath: String,
        targetGrantId: String,
        targetPath: String,
    ): String
}
