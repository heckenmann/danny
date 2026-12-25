/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.workspace.WorkspaceFileService
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/**
 * Publishes exactly one explicitly selected PDF attachment as an opaque managed file.
 *
 * The staging directory is application-owned and must share the workspace filesystem.
 * PDF-supplied names are metadata only; this operation never opens or executes a payload.
 */
internal class WorkspacePdfAttachmentImport(
    private val files: WorkspaceFileService,
    private val privateStaging: Path,
    process: PdfAttachmentProcess,
) {
    private val access = files.pdfAttachmentAccess(privateStaging, process)

    /** Resolves and validates the selection before creating a publishable file. */
    fun importSelected(
        fileId: String,
        selection: ManagedPdfAttachmentSelection,
    ): WorkspaceFileRecord {
        val content = access.read(fileId, selection)
        val partial = Files.createTempFile(privateStaging, ".danny-transfer-", ".part")
        try {
            Files.write(partial, content, WRITE, TRUNCATE_EXISTING)
            return files.importVerifiedFile("imports", "pdf-attachment-${selection.index + 1}.bin", partial)
        } finally {
            Files.deleteIfExists(partial)
        }
    }
}
