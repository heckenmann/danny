/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Workspace file operations used by the presentation client. */
interface WorkspaceFilePort {
    /** Returns the displayable managed workspace root. */
    fun workspaceRoot(): String

    /** Lists persisted workspace file metadata. */
    fun listFiles(): List<WorkspaceFile>

    /** Lists workspace-relative directories, including empty directories. */
    fun listDirectories(): List<String>

    /** Creates a directory below the supplied workspace-relative parent directory. */
    fun createDirectory(
        parentDirectory: String,
        name: String,
    ): String

    /** Imports an already bounded inline payload; use upload sessions for arbitrary files. */
    fun importFile(
        directory: String,
        name: String,
        bytes: ByteArray,
    ): WorkspaceFile

    /** Returns downloads that are currently running or paused. */
    fun activeDownloads(): List<WorkspaceDownload> = emptyList()

    /** Pauses one active download. */
    fun pauseDownload(id: String) = Unit

    /** Resumes one paused download. */
    fun resumeDownload(id: String) = Unit

    /** Retries a failed download using its original validated request. */
    fun retryDownload(id: String) = Unit

    /** Cancels one active download and removes its partial workspace data. */
    fun cancelDownload(id: String) = Unit

    /** Registers a listener for download progress changes. */
    fun addDownloadListener(listener: () -> Unit): AutoCloseable

    /** Creates a generated managed file. */
    fun createManagedFile(
        directoryName: String,
        requestedName: String,
        bytes: ByteArray,
        mimeType: String? = null,
    ): WorkspaceFile

    /** Synchronizes persisted metadata with files on disk. */
    fun syncMetadataWithFilesystem(): WorkspaceSyncResult

    /** Renames one managed file. */
    fun renameFile(
        id: String,
        requestedName: String,
    ): WorkspaceFile

    /** Deletes one managed file. */
    fun deleteFile(id: String): Boolean

    /** Deletes a managed directory, optionally including all descendants. */
    fun deleteDirectory(
        relativePath: String,
        recursive: Boolean = false,
    ): WorkspaceDirectoryDeletion

    /** Applies a bounded server-owned batch and returns one outcome per input, in the same order. */
    fun applyMutations(mutations: List<WorkspaceMutation>): List<WorkspaceMutationOutcome> =
        error("Workspace batch mutations are not available")

    /** Reads a complete payload only for bounded previews; use a read session for arbitrary files. */
    fun readBytes(relativePath: String): ByteArray

    /** Opens a bounded positional read using the file's persistent workspace record ID. */
    fun openFileRead(fileId: String): WorkspaceFileRead

    /** Reads up to a bounded number of bytes at the requested offset. */
    fun readFileRange(
        sessionId: String,
        offset: Long,
        maximumBytes: Int,
    ): ByteArray

    /** Closes a read session when it is complete or cancelled. */
    fun closeFileRead(sessionId: String)

    /** Reads a complete text document or a bounded read-only preview by managed record ID. */
    fun readEditorText(fileId: String): WorkspaceEditorText = error("The workspace text editor is not available")

    /** Saves complete UTF-8 text only if it still replaces the specified revision. */
    fun saveEditorText(
        fileId: String,
        text: String,
        expectedRevision: String,
    ): WorkspaceEditorSaveResult = error("The workspace text editor is not available")

    /** Starts a bounded upload for the supplied workspace-relative destination and returns its opaque handle. */
    fun beginFileUpload(
        directory: String,
        name: String,
        sizeBytes: Long,
    ): String

    /** Writes a bounded chunk at the acknowledged offset and returns the next acknowledged offset. */
    fun appendFileUpload(
        sessionId: String,
        offset: Long,
        bytes: ByteArray,
    ): Long

    /** Verifies and registers the uploaded file after all declared bytes have arrived. */
    fun finishFileUpload(
        sessionId: String,
        sha256: ByteArray?,
    ): WorkspaceFile

    /** Discards an unfinished upload. */
    fun abortFileUpload(sessionId: String)

    /** Registers a listener for server-side workspace changes. */
    fun addListener(listener: () -> Unit): AutoCloseable
}

/** Safe information returned when a workspace file read is opened. */
data class WorkspaceFileRead(
    /** Opaque handle for this read session. */
    val sessionId: String,
    /** File length when the session was opened. */
    val sizeBytes: Long,
)

/** Persisted workspace file metadata exposed to the UI. */
@Serializable
data class WorkspaceFile(
    /** Stable metadata identifier used to rename or delete the file. */
    val id: String,
    /** File location relative to the managed workspace root. */
    val relativePath: String,
    /** Source or requested name recorded independently of the stored path. */
    val originalName: String,
    /** Media type used to identify the file contents. */
    val mimeType: String,
    /** Size of the stored file in bytes. */
    val sizeBytes: Long,
    /** SHA-256 digest when the stored file contents have been fully observed. */
    val sha256: String?,
    /** Timestamp when the file metadata was first recorded. */
    val importedAt: String,
    /** Timestamp of the most recent metadata update. */
    val updatedAt: String,
    /** Last modification time observed directly from the managed file, when it still exists. */
    val modifiedAt: String? = null,
)

/** Counts produced by workspace metadata synchronization. */
@Serializable
data class WorkspaceSyncResult(
    /** Metadata records created for files discovered on disk. */
    val added: Int,
    /** Existing metadata records refreshed from files on disk. */
    val updated: Int,
    /** Stale records removed because their files were absent. */
    val removed: Int,
    /** Number of managed file records remaining after synchronization. */
    val total: Int,
)

/** Result of deleting a managed workspace directory. */
@Serializable
data class WorkspaceDirectoryDeletion(
    /** Workspace-relative location of the removed directory. */
    val relativePath: String,
    /** Whether the deletion included descendants. */
    val recursive: Boolean,
    /** Number of files removed from disk by the operation. */
    val deletedFiles: Int,
    /** Number of persisted file records deleted by the operation. */
    val deletedMetadata: Int,
)

/** Server-owned download progress exposed to the file browser. */
@Serializable
data class WorkspaceDownload(
    /** Identifier used to pause, resume, or cancel this transfer. */
    val id: String,
    /** Workspace-relative destination for the downloaded file. */
    val relativePath: String,
    /** Current transfer lifecycle state. */
    val state: WorkspaceDownloadState,
    /** Number of bytes already downloaded. */
    val downloadedBytes: Long,
    /** Expected transfer size, when the server knows it. */
    val totalBytes: Long? = null,
    /** Safe, concise failure detail for a failed transfer. */
    val failureMessage: String? = null,
)

/** State of one server-owned workspace download. */
@Serializable
enum class WorkspaceDownloadState {
    DOWNLOADING,
    PAUSED,
    FINALIZING,
    FAILED,
}
