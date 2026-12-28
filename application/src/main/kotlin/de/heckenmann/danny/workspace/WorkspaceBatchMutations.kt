/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.protocol.WorkspaceDirectoryReplacementRevision
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationFailure
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlin.coroutines.cancellation.CancellationException

/** Names an occupied destination using only its authorized workspace-relative path. */
internal class WorkspaceDestinationConflict(
    val relativePath: String,
    val replacement: WorkspaceReplacementRevision? = null,
    val directoryReplacement: WorkspaceDirectoryReplacementRevision? = null,
) : IllegalArgumentException("Workspace target already exists")

/** Prevents moving or copying a directory containing unfinished transfer data. */
internal class WorkspaceDirectoryTransferInProgress : IllegalStateException("Workspace transfer is in progress")

private const val MAX_MUTATIONS_PER_BATCH = 100

/** Applies independent workspace mutations in order, preserving successful items if a later item fails. */
internal class WorkspaceBatchMutations(
    private val files: WorkspaceFileService,
) {
    /** Rejects oversized batches before applying any item and does not swallow cancellation. */
    fun apply(mutations: List<WorkspaceMutation>): List<WorkspaceMutationOutcome> {
        require(mutations.size <= MAX_MUTATIONS_PER_BATCH) { "Too many workspace operations in one request" }
        return mutations.map { mutation ->
            checkLocalCopyCancellation()
            applyOne(mutation)
        }
    }

    private fun applyOne(mutation: WorkspaceMutation): WorkspaceMutationOutcome =
        try {
            when (mutation) {
                is WorkspaceMutation.Transfer -> transfer(mutation)
                is WorkspaceMutation.Rename -> rename(mutation)
                is WorkspaceMutation.Delete -> delete(mutation)
            }
        } catch (failure: WorkspaceDestinationConflict) {
            WorkspaceMutationOutcome.Conflict(failure.relativePath, failure.replacement, failure.directoryReplacement)
        } catch (_: WorkspaceDirectoryTransferInProgress) {
            WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.TRANSFER_IN_PROGRESS)
        } catch (failure: InterruptedIOException) {
            throw failure
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw failure
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: WorkspaceFileException) {
            WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.SOURCE_UNAVAILABLE)
        } catch (_: IllegalArgumentException) {
            WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.INVALID_DESTINATION)
        } catch (_: Exception) {
            WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.OPERATION_FAILED)
        }

    private fun transfer(mutation: WorkspaceMutation.Transfer): WorkspaceMutationOutcome =
        when (val source = mutation.source) {
            is WorkspaceMutationSource.File -> {
                val transferred =
                    files.transferSelectedFile(
                        source.id,
                        mutation.destinationDirectory,
                        mutation.move,
                        mutation.requestedName,
                        mutation.expectedDestination,
                    )
                WorkspaceMutationOutcome.Applied(transferred.relativePath)
            }

            is WorkspaceMutationSource.Directory -> {
                require(mutation.expectedDestination == null) { "File replacement is unavailable for directories" }
                if (mutation.move) {
                    WorkspaceMutationOutcome.Applied(
                        files.moveSelectedDirectory(
                            source.relativePath,
                            mutation.destinationDirectory,
                            mutation.requestedName,
                            mutation.expectedDirectoryDestination,
                        ),
                    )
                } else {
                    WorkspaceMutationOutcome.Applied(
                        files.copySelectedDirectory(
                            source.relativePath,
                            mutation.destinationDirectory,
                            mutation.requestedName,
                            mutation.expectedDirectoryDestination,
                        ),
                    )
                }
            }
        }

    private fun rename(mutation: WorkspaceMutation.Rename): WorkspaceMutationOutcome =
        when (val source = mutation.source) {
            is WorkspaceMutationSource.File -> {
                val renamed = files.renameFile(source.id, mutation.requestedName)
                WorkspaceMutationOutcome.Applied(renamed.relativePath)
            }

            is WorkspaceMutationSource.Directory -> {
                val parent = source.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
                WorkspaceMutationOutcome.Applied(files.moveSelectedDirectory(source.relativePath, parent, mutation.requestedName))
            }
        }

    private fun delete(mutation: WorkspaceMutation.Delete): WorkspaceMutationOutcome =
        when (val source = mutation.source) {
            is WorkspaceMutationSource.File ->
                if (files.deleteFile(source.id)) {
                    WorkspaceMutationOutcome.Applied(null)
                } else {
                    WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.SOURCE_UNAVAILABLE)
                }

            is WorkspaceMutationSource.Directory -> deleteDirectory(source.relativePath, mutation.recursive)
        }

    private fun deleteDirectory(
        relativePath: String,
        recursive: Boolean,
    ): WorkspaceMutationOutcome {
        val directory = WorkspaceFileDirectories.existing(relativePath, files.workspaceRoot(), asSource = true)
        if (!recursive && Files.list(directory).use { it.findAny().isPresent }) {
            return WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.RECURSIVE_CONFIRMATION_REQUIRED)
        }
        check(Files.isDirectory(directory, NOFOLLOW_LINKS))
        files.deleteDirectory(relativePath, recursive)
        return WorkspaceMutationOutcome.Applied(null)
    }
}
