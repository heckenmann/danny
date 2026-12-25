/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.agent.tools.api.ToolPdfAttachment
import de.heckenmann.danny.agent.tools.api.ToolPdfAttachmentListing
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.WorkspaceStagingLease
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import java.nio.file.Path

/** Supplies the model-facing operations for embedded files when a packaged parser is available. */
@Component
class WorkspacePdfAttachmentToolOperations internal constructor(
    private val files: WorkspaceFileService,
    private val dataRoot: Path,
    discoverProcess: () -> PdfAttachmentProcess?,
) {
    /** Loads the parser from the installed application, never from the workspace. */
    @Autowired
    constructor(
        files: WorkspaceFileService,
        @Qualifier("serverDataRoot") dataRoot: Path,
    ) : this(files, dataRoot, ::installedPdfAttachmentProcess)

    private val process by lazy(discoverProcess)

    /** Resolves a managed file and lists its attachment metadata without extracting data. */
    internal fun list(fileId: String): ToolPdfAttachmentListing =
        withStaging { staging, worker ->
            val listing = files.pdfAttachmentAccess(staging, worker).list(fileId)
            ToolPdfAttachmentListing(
                listing.revision,
                listing.entries.map { ToolPdfAttachment(it.selectionIndex, it.displayName, it.canRead) },
            )
        }

    /** Copies only the attachment selected from the exact PDF revision into the managed workspace. */
    internal fun importSelected(
        fileId: String,
        revision: String,
        index: Int,
    ): WorkspaceFileRecord =
        withStaging { staging, worker ->
            val selection = ManagedPdfAttachmentSelection(fileId, revision, index)
            WorkspacePdfAttachmentImport(files, staging, worker).importSelected(fileId, selection)
        }

    private fun <T> withStaging(operation: (Path, PdfAttachmentProcess) -> T): T {
        val worker = checkNotNull(process) { "An isolated PDF attachment worker is unavailable on this system" }
        return WorkspaceStagingLease.create(dataRoot).use { lease -> operation(lease.directory, worker) }
    }
}
