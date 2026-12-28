/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Identifies one source without exposing its server-side filesystem location. */
@Serializable
sealed interface WorkspaceMutationSource {
    /** Persistent record identity, so a replacement at the old path is not mistaken for this file. */
    @Serializable
    @SerialName("file")
    data class File(
        /** Existing workspace file record identifier. */
        val id: String,
    ) : WorkspaceMutationSource

    /** A directory relative to the managed workspace root. */
    @Serializable
    @SerialName("directory")
    data class Directory(
        /** Workspace-relative directory; the workspace root is not a mutable source. */
        val relativePath: String,
    ) : WorkspaceMutationSource
}

/** One operation submitted to the workspace server. */
@Serializable
sealed interface WorkspaceMutation {
    /** Places a copy or move below a selected directory. */
    @Serializable
    @SerialName("transfer")
    data class Transfer(
        /** Existing source to copy or move. */
        val source: WorkspaceMutationSource,
        /** Destination directory relative to the workspace; empty means the root. */
        val destinationDirectory: String,
        /** Whether the source is removed after successful publication. */
        val move: Boolean,
        /** Optional alternate name entered when resolving a collision. */
        val requestedName: String? = null,
        /** Destination revision explicitly approved by the user after a collision. */
        val expectedDestination: WorkspaceReplacementRevision? = null,
        /** Directory tree revision explicitly approved after a directory collision. */
        val expectedDirectoryDestination: WorkspaceDirectoryReplacementRevision? = null,
    ) : WorkspaceMutation

    /** Renames an existing entry without changing its parent. */
    @Serializable
    @SerialName("rename")
    data class Rename(
        /** Existing entry to rename. */
        val source: WorkspaceMutationSource,
        /** New basename, not a path. */
        val requestedName: String,
    ) : WorkspaceMutation

    /** Deletes one explicit entry. */
    @Serializable
    @SerialName("delete")
    data class Delete(
        /** Existing entry to delete. */
        val source: WorkspaceMutationSource,
        /** Whether the user explicitly confirmed deleting directory descendants. */
        val recursive: Boolean = false,
    ) : WorkspaceMutation
}

/** Per-item result in request order; a failing item does not imply earlier items were rolled back. */
@Serializable
sealed interface WorkspaceMutationOutcome {
    /** The requested operation completed and its result is visible in the workspace. */
    @Serializable
    @SerialName("applied")
    data class Applied(
        /** Resulting workspace-relative path, or null when the operation was a delete. */
        val relativePath: String?,
    ) : WorkspaceMutationOutcome

    /** Publication was refused because the destination is already occupied. */
    @Serializable
    @SerialName("conflict")
    data class Conflict(
        /** Workspace-relative name the user can resolve or skip. */
        val relativePath: String,
        /** Available when this destination supports guarded replacement. */
        val replacement: WorkspaceReplacementRevision? = null,
        /** Available when this destination is a managed directory with a verified tree revision. */
        val directoryReplacement: WorkspaceDirectoryReplacementRevision? = null,
    ) : WorkspaceMutationOutcome

    /** The server refused the item or could not complete it. */
    @Serializable
    @SerialName("rejected")
    data class Rejected(
        /** Safe reason without a raw filesystem exception or absolute path. */
        val reason: WorkspaceMutationFailure,
    ) : WorkspaceMutationOutcome
}

/** Identifies the managed destination and the content observed at conflict time. */
@Serializable
data class WorkspaceReplacementRevision(
    /** Stable identifier of the observed destination record. */
    val fileId: String,
    /** Update timestamp of the observed metadata record. */
    val updatedAt: String,
    /** Digest of the verified destination bytes. */
    val sha256: String,
)

/** Content revision for a managed directory, including its relative entries and regular-file bytes. */
@Serializable
data class WorkspaceDirectoryReplacementRevision(
    /** Workspace-relative directory that was shown in the conflict dialog. */
    val relativePath: String,
    /** Digest of the complete validated directory tree. */
    val sha256: String,
)

/** Machine-readable reasons for rejected workspace mutation items. */
@Serializable
enum class WorkspaceMutationFailure {
    SOURCE_UNAVAILABLE,
    INVALID_DESTINATION,
    RECURSIVE_CONFIRMATION_REQUIRED,
    TRANSFER_IN_PROGRESS,
    OPERATION_FAILED,
}
