/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.rangeSource
import java.nio.file.Path

/**
 * Connects PDF attachment parsing to the existing guarded managed-file resolver.
 *
 * The application supplies a private staging directory and an already restricted parser process.
 * The file ID is always resolved by the workspace service, never used as a path or worker argument.
 */
internal fun WorkspaceFileService.pdfAttachmentAccess(
    privateStaging: Path,
    process: PdfAttachmentProcess,
): ManagedPdfAttachmentAccess =
    ManagedPdfAttachmentAccess(
        openAuthorizedFile = { fileId -> rangeSource(fileId).openFileRead() },
        staging = privateStaging,
        process = process,
    )
