/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.protocol.FileContentRead
import java.io.IOException
import java.nio.file.Path

/** Addresses one listed attachment in one exact managed workspace file revision. */
internal data class ManagedPdfAttachmentSelection(
    /** Stable workspace file ID, not a local path. */
    val fileId: String,
    /** Revision returned with the attachment listing. */
    val revision: String,
    /** Ordinal within that revision's catalog. */
    val index: Int,
)

/** Metadata-only result whose entries must be selected by ID, revision, and ordinal. */
internal data class ManagedPdfAttachmentListing(
    /** The workspace file whose contents were copied for this listing. */
    val fileId: String,
    /** Content revision that must accompany any later read. */
    val revision: String,
    /** Bounded metadata; the PDF-provided names are not paths. */
    val entries: List<PdfAttachmentInfo>,
)

/** Binds catalog and extraction to authorized file reads supplied by the workspace adapter. */
internal class ManagedPdfAttachmentAccess(
    private val openAuthorizedFile: (String) -> FileContentRead,
    private val staging: Path,
    private val process: PdfAttachmentProcess,
) {
    /** Lists metadata only, never extracts or opens attached files. */
    fun list(fileId: String): ManagedPdfAttachmentListing =
        snapshot(fileId).use { copy ->
            ManagedPdfAttachmentListing(fileId, copy.revision, process.list(copy))
        }

    /** Resolves the selected file again and rejects a different file or changed contents. */
    fun read(
        fileId: String,
        selection: ManagedPdfAttachmentSelection,
    ): ByteArray {
        if (selection.fileId != fileId) throw IOException("The attachment selection belongs to a different PDF")
        return snapshot(fileId).use { copy -> process.read(copy, selection.revision, selection.index) }
    }

    private fun snapshot(fileId: String): ManagedPdfAttachmentSnapshot =
        ManagedPdfAttachmentSnapshot.stage(openAuthorizedFile(fileId), staging)
}
