/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import org.apache.pdfbox.Loader
import java.nio.file.Path

/** Performs content reads for the workspace file facade. */
internal class WorkspaceFileContentOperations(
    private val store: WorkspaceFileStore,
    private val mimeDetector: WorkspaceMimeTypeDetector,
    private val resolvePath: (String) -> Path,
) {
    /** Computes the current SHA-256 hash for a managed file. */
    fun hash(record: WorkspaceFileRecord): String = WorkspaceFilePaths.sha256(resolvePath(record.relativePath), cancellable = true)

    /** Reads bounded UTF-8 text from a managed file. */
    fun readText(record: WorkspaceFileRecord): String = readWorkspaceTextPrefix(resolvePath(record.relativePath), MAX_TEXT_CHARS)

    /** Reads a bounded binary file without allowing stale metadata to allocate unbounded memory. */
    fun readBytes(
        record: WorkspaceFileRecord,
        maximumBytes: Long,
    ): ByteArray = readWorkspacePreviewBytes(resolvePath(record.relativePath), maximumBytes)

    /** Extracts and caches text from a managed PDF. */
    fun extractPdfText(record: WorkspaceFileRecord): WorkspaceFileText {
        val path = resolvePath(record.relativePath)
        if (record.sha256 != null) record.extractedText?.let { return WorkspaceFileText(it.take(MAX_TEXT_CHARS), cached = true) }
        val text =
            Loader.loadPDF(path.toFile()).use { document ->
                document.readTextPrefix(MAX_TEXT_CHARS)
            }
        // A text extraction from an older observation cannot restore metadata another writer replaced.
        if (record.sha256 != null) {
            store.reconcileWorkspaceFile(record, record.copy(extractedText = text, updatedAt = java.time.Instant.now()))
        }
        return WorkspaceFileText(text, cached = false)
    }

    /** Reads image dimensions and metadata. */
    fun imageInfo(record: WorkspaceFileRecord): WorkspaceImageInfo = WorkspaceImageMetadata.info(resolvePath(record.relativePath))

    /** Returns bounded base64 bytes for image/tool transport. */
    fun imageBytes(record: WorkspaceFileRecord): WorkspaceImageBytes = WorkspaceImageMetadata.bytes(resolvePath(record.relativePath))

    /** Detects a managed file MIME type from bounded content bytes. */
    fun detectMimeType(record: WorkspaceFileRecord): WorkspaceMimeTypeInfo =
        mimeDetector.metadata(resolvePath(record.relativePath), record.mimeType)

    /** Renders one PDF page and delegates persistence of the generated preview. */
    fun renderPdfPage(
        record: WorkspaceFileRecord,
        page: Int,
        createManagedFile: (String, String, ByteArray, String?) -> WorkspaceFileRecord,
    ): WorkspaceFileRecord {
        require(page >= 1) { "PDF page must be >= 1" }
        val path = resolvePath(record.relativePath)
        val pageText =
            Loader.loadPDF(path.toFile()).use { document ->
                document.readTextPrefix(MAX_PDF_PREVIEW_CHARS, page)
            }
        val requestedName = "${path.fileName.toString().substringBeforeLast('.', path.fileName.toString())}-page-$page.png"
        return createManagedFile(
            "generated",
            requestedName,
            PdfPagePreviewRenderer.render(path.fileName.toString(), page, pageText),
            "image/png",
        )
    }

    private companion object {
        const val MAX_TEXT_CHARS = 120_000
        const val MAX_PDF_PREVIEW_CHARS = 12_000
    }
}
