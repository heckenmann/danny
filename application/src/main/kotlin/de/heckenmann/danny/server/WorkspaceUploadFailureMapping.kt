/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.workspace.StagedFileWriteException
import de.heckenmann.danny.workspace.StagedFileWriteFailure
import java.io.IOException
import java.nio.file.FileAlreadyExistsException

/** Uses only trusted classifications, not raw filesystem paths or exception messages. */
internal fun IOException.toWorkspaceUploadFailure(): WorkspaceFileException =
    when {
        this is FileAlreadyExistsException ->
            WorkspaceFileException("Destination file already exists", "Retry to choose a new workspace name.", retryable = true)
        this is StagedFileWriteException ->
            when (reason) {
                StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE ->
                    WorkspaceFileException("Not enough free space", "Free storage on the workspace volume and retry.", retryable = true)
                StagedFileWriteFailure.TRANSFER_INTERRUPTED ->
                    WorkspaceFileException("File transfer ended early", "Keep the source available and retry the import.", retryable = true)
                StagedFileWriteFailure.DESTINATION_UNAVAILABLE ->
                    WorkspaceFileException(
                        "Could not safely publish the file",
                        "Use a writable workspace on the staging volume that supports hard links.",
                        retryable = true,
                    )
                StagedFileWriteFailure.CHECKSUM_MISMATCH ->
                    WorkspaceFileException(
                        "File integrity check failed",
                        "Reopen the original file and retry the import.",
                        retryable = true,
                    )
            }
        else ->
            WorkspaceFileException("Could not import the file", "Check the available storage and try again.", retryable = true)
    }
