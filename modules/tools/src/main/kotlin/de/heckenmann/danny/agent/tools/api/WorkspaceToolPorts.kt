/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.api

import reactor.core.publisher.Mono
import java.time.Instant

/** Managed workspace-file operations needed by the workspace file tool. */
interface WorkspaceFileToolPort {
    /** Lists managed files. */
    fun list(): List<ToolWorkspaceFile>

    /** Lists managed workspace directories, including empty directories. */
    fun listDirectories(): List<String>

    /** Creates a directory in the managed workspace. */
    fun createDirectory(
        parentDirectory: String,
        name: String,
    ): String

    /** Searches managed files below the canonicalized directory [path]. */
    fun search(
        query: String,
        mimeType: String? = null,
        path: String = "",
    ): ToolWorkspaceSearch

    /** Finds managed workspace files below [path] whose path matches [pattern]. */
    fun glob(
        path: String,
        pattern: String,
    ): List<ToolWorkspaceFile>

    /** Finds text lines below [path] that contain [query], case-insensitively. */
    fun grep(
        query: String,
        path: String,
    ): List<ToolWorkspaceTextMatch>

    /** Synchronizes persisted metadata. */
    fun sync(): ToolWorkspaceSync

    /** Resolves one managed file. */
    fun requireFile(
        id: String?,
        path: String?,
    ): ToolWorkspaceFile

    /** Resolves metadata without computing a digest before bounded or streaming content work. */
    fun requireFileWithoutContent(
        id: String?,
        path: String?,
    ): ToolWorkspaceFile = requireFile(id, path)

    /** Deletes one managed file and its persisted metadata. */
    fun delete(file: ToolWorkspaceFile): Boolean

    /** Deletes a managed workspace directory, optionally including descendants. */
    fun deleteDirectory(
        relativePath: String,
        recursive: Boolean = false,
    ): ToolWorkspaceDirectoryDeletion

    /** Hashes one file. */
    fun hash(file: ToolWorkspaceFile): String

    /** Reads bounded text. */
    fun readText(file: ToolWorkspaceFile): String

    /** Reads complete editable text and its exact write precondition. */
    fun readEditableText(file: ToolWorkspaceFile): ToolEditableText =
        throw UnsupportedOperationException("Editable workspace text is unavailable")

    /** Publishes text using the explicit destination precondition. */
    fun publishText(
        relativePath: String,
        content: String,
        intent: ToolTextWriteIntent,
    ): ToolWorkspaceFile = throw UnsupportedOperationException("Conditional workspace text writes are unavailable")

    /** Writes text to a workspace-relative path and returns its managed metadata. */
    fun writeText(
        relativePath: String,
        content: String,
    ): ToolWorkspaceFile

    /** Replaces one exact occurrence of [oldText] in a managed workspace text file. */
    fun editText(
        path: String,
        oldText: String,
        newText: String,
    ): ToolWorkspaceFile

    /** Copies one managed regular file to a new workspace-relative target path. */
    fun copy(
        sourcePath: String,
        targetPath: String,
    ): ToolWorkspaceFile

    /** Moves one managed regular file to a new workspace-relative target path. */
    fun move(
        sourcePath: String,
        targetPath: String,
    ): ToolWorkspaceFile

    /** Gets editor eligibility and format without opening a window. */
    fun editorMetadata(file: ToolWorkspaceFile): ToolWorkspaceEditorMetadata = ToolWorkspaceEditorMetadata(null, false)

    /** Extracts PDF text. */
    fun extractPdfText(file: ToolWorkspaceFile): ToolExtractedText

    /** Lists bounded metadata from a managed PDF when a restricted worker is available. */
    fun listPdfAttachments(file: ToolWorkspaceFile): ToolPdfAttachmentListing =
        throw UnsupportedOperationException("PDF attachment processing is unavailable")

    /** Imports a single explicitly selected attachment using a previously listed PDF revision. */
    fun importPdfAttachment(
        file: ToolWorkspaceFile,
        revision: String,
        index: Int,
    ): ToolWorkspaceFile = throw UnsupportedOperationException("PDF attachment processing is unavailable")

    /** Renders one PDF page. */
    fun renderPdfPage(
        file: ToolWorkspaceFile,
        page: Int,
    ): ToolWorkspaceFile

    /** Reads image metadata. */
    fun imageInfo(file: ToolWorkspaceFile): ToolImageInfo

    /** Reads encoded image bytes. */
    fun imageBytes(file: ToolWorkspaceFile): ToolImageBytes

    /** Explicitly sends a bounded managed file to the calling agent's selected native file-capable provider. */
    fun analyzeFileReactive(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): Mono<ToolFileAnalysis> = Mono.error(UnsupportedOperationException("Native file analysis is not configured"))

    /** Analyzes an image through the active model. */
    fun analyzeImage(
        file: ToolWorkspaceFile,
        prompt: String,
    ): ToolImageAnalysis

    /** Analyzes an image through the active model without blocking the server tool pipeline. */
    fun analyzeImageReactive(
        file: ToolWorkspaceFile,
        prompt: String,
    ): Mono<ToolImageAnalysis> = Mono.fromCallable { analyzeImage(file, prompt) }

    /** Analyzes an image under an authenticated sub-agent's model capability assignment. */
    fun analyzeImage(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): ToolImageAnalysis = analyzeImage(file, prompt)

    /** Uses the assigned sub-agent model for reactive vision calls when supported. */
    fun analyzeImageReactive(
        file: ToolWorkspaceFile,
        prompt: String,
        agentId: String?,
    ): Mono<ToolImageAnalysis> = analyzeImageReactive(file, prompt)

    /** Detects a managed file MIME type from its content rather than its name. */
    fun detectMimeType(file: ToolWorkspaceFile): ToolMimeType

    /** Downloads a remote resource into the managed workspace. */
    fun download(request: ToolDownloadRequest): ToolWorkspaceFile = error("Workspace downloads are not configured")

    /** Downloads with invocation-local measured progress; adapters may override their transfer observer. */
    fun download(
        request: ToolDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
    ): ToolWorkspaceFile = download(request).also { onProgress(it.sizeBytes, it.sizeBytes) }

    /** Observes canonical transfer lifecycle as well as measured progress. */
    fun download(
        request: ToolDownloadRequest,
        onProgress: (Long, Long?) -> Unit,
        onPhase: (ToolDownloadPhase) -> Unit,
    ): ToolWorkspaceFile = download(request, onProgress).also { onPhase(ToolDownloadPhase.COMPLETED) }
}

/** Transfer transitions exposed by the server-owned download lifecycle. */
enum class ToolDownloadPhase {
    STARTED,
    PAUSED,
    RESUMED,
    COMPLETED,
    CANCELLED,
    FAILED,
}

/** Managed workspace-file projection. */
data class ToolWorkspaceFile(
    /** Persistent identifier for operations on the managed file. */
    val id: String,
    /** File location relative to the workspace root. */
    val relativePath: String,
    /** Original file name recorded by the importer. */
    val originalName: String,
    /** Media type recorded in workspace metadata. */
    val mimeType: String,
    /** Size of the managed file in bytes. */
    val sizeBytes: Long,
    /** SHA-256 digest when the managed file contents have been fully observed. */
    val sha256: String?,
    /** Whether extracted text is available for this file. */
    val hasExtractedText: Boolean,
    /** Time when the managed file was imported. */
    val importedAt: Instant,
    /** Time of the most recent metadata update. */
    val updatedAt: Instant,
)

/** One workspace search match. */
data class ToolWorkspaceMatch(
    /** Classification of the field or content that matched the search. */
    val matchType: String,
    /** Bounded excerpt returned for the search match. */
    val snippet: String,
    /** Workspace file associated with the match. */
    val file: ToolWorkspaceFile,
)

/** Workspace search result. */
data class ToolWorkspaceSearch(
    /** Original search term applied to the workspace. */
    val query: String,
    /** Managed-file matches returned by the search. */
    val matches: List<ToolWorkspaceMatch>,
    /** Whether some scoped files have content metadata that has not been calculated. */
    val incompleteMetadata: Boolean = false,
)

/** One bounded line match from a managed workspace text file. */
data class ToolWorkspaceTextMatch(
    /** Workspace-relative path of the text file containing the match. */
    val path: String,
    /** Number of the matching line in the file. */
    val line: Int,
    /** Bounded excerpt from the matching line. */
    val snippet: String,
)

/** Workspace synchronization counts. */
data class ToolWorkspaceSync(
    /** Metadata records inserted for files discovered on disk. */
    val added: Int,
    /** Records refreshed for existing managed files. */
    val updated: Int,
    /** Stale records removed during synchronization. */
    val removed: Int,
    /** Number of records remaining after synchronization. */
    val total: Int,
)

/** Result of deleting a managed workspace directory. */
data class ToolWorkspaceDirectoryDeletion(
    /** Workspace-relative location of the removed directory. */
    val relativePath: String,
    /** Whether descendants were included in the operation. */
    val recursive: Boolean,
    /** Number of descendant files removed from disk. */
    val deletedFiles: Int,
    /** Number of associated metadata records removed. */
    val deletedMetadata: Int,
)

/** Extracted PDF text and cache state. */
data class ToolExtractedText(
    /** Whether the extracted text came from the existing cache. */
    val cached: Boolean,
    /** Extracted text returned for the PDF. */
    val text: String,
)

/** Safe image metadata. */
data class ToolImageInfo(
    /** Media type of the inspected image. */
    val mimeType: String,
    /** Width of the image in pixels. */
    val width: Int,
    /** Height of the image in pixels. */
    val height: Int,
    /** Size of the encoded source image in bytes. */
    val sizeBytes: Long,
    /** SHA-256 digest of the inspected image. */
    val sha256: String,
)

/** Base64 image payload. */
data class ToolImageBytes(
    /** Media type to use when decoding the image payload. */
    val mimeType: String,
    /** Base64 representation of the encoded image bytes. */
    val base64: String,
)

/** Vision-model response projection. */
data class ToolImageAnalysis(
    /** Identifier of the vision model that produced the response. */
    val model: String,
    /** Text produced by the vision model. */
    val content: String,
)

/** Native file-model response; file bytes are never returned in tool history. */
data class ToolFileAnalysis(
    /** Identifier of the model that processed the native file. */
    val model: String,
    /** Model response text; excludes the input file bytes. */
    val content: String,
)

/** Content-derived MIME metadata for a managed workspace file. */
data class ToolMimeType(
    /** Media type inferred from file contents. */
    val detectedMimeType: String,
    /** Media type previously recorded in workspace metadata. */
    val storedMimeType: String,
    /** Size of the inspected file in bytes. */
    val sizeBytes: Long,
    /** SHA-256 digest of the inspected file. */
    val sha256: String,
)

/** Model-requested remote workspace download. */
data class ToolDownloadRequest(
    /** Remote source URL for the requested download. */
    val source: String,
    /** Optional target directory relative to the workspace root. */
    val directory: String?,
    /** Optional target filename within the destination directory. */
    val filename: String?,
)

/** Workspace-layout operations needed by the layout tool. */
interface WorkspaceLayoutToolPort {
    /** Serializes the current public layout report. */
    fun reportJson(): String

    /** Reads mutable window states. */
    fun windows(): List<ToolWindowState>

    /** Applies states and serializes the resulting layout. */
    fun apply(windows: List<ToolWindowState>): String
}

/** Tool-owned mutable workspace-window state. */
data class ToolWindowState(
    /** Stable identifier used to apply this state to a workspace panel. */
    val id: String,
    /** Position of the panel relative to other workspace panels. */
    val order: Int,
    /** Whether the panel is shown in the workspace. */
    val visible: Boolean,
    /** Preferred panel width used when laying out the workspace. */
    val preferredWidth: Double,
)

/** Metadata an agent can use to point the user to the workspace text editor. */
data class ToolWorkspaceEditorMetadata(
    /** Editor language hint, or null when the editor cannot interpret the file. */
    val language: String?,
    /** Whether the server returned a complete editable revision. */
    val isTextEditable: Boolean,
)

/** A revision-bound catalog with PDF-provided, informational labels. */
data class ToolPdfAttachmentListing(
    /** Content revision that must accompany an explicit import. */
    val revision: String,
    /** Entries do not contain or execute any attached data. */
    val entries: List<ToolPdfAttachment>,
)

/** Metadata for a selectable embedded PDF file. */
data class ToolPdfAttachment(
    /** Zero-based index valid only in the listed PDF revision. */
    val index: Int,
    /** Untrusted embedded label, never a destination filename. */
    val displayName: String,
    /** Whether the parser supports this attachment's encoding. */
    val canRead: Boolean,
)
