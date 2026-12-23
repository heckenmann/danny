/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/**
 * Publishes an already verified partial without replacing a concurrent destination.
 * The caller resolves the authorized target immediately before calling and owns staging cleanup.
 */
internal fun <T> publishStagedWorkspaceFile(
    partial: Path,
    destination: Path,
    persist: (Path) -> T,
): T {
    require(Files.isRegularFile(partial, NOFOLLOW_LINKS)) { "The staged transfer is not a regular file" }
    // Both paths must be on the same filesystem. Fail closed if atomic no-clobber publication is unavailable.
    try {
        Files.createLink(destination, partial)
    } catch (failure: FileAlreadyExistsException) {
        throw failure
    } catch (failure: UnsupportedOperationException) {
        throw StagedFileWriteException(StagedFileWriteFailure.DESTINATION_UNAVAILABLE, failure)
    } catch (failure: IOException) {
        throw StagedFileWriteException(StagedFileWriteFailure.DESTINATION_UNAVAILABLE, failure)
    }
    return try {
        persist(destination)
    } catch (failure: Exception) {
        try {
            // Do not remove a different entry if the file was externally replaced during the failed save.
            if (Files.isRegularFile(destination, NOFOLLOW_LINKS) && Files.isSameFile(partial, destination)) {
                Files.deleteIfExists(destination)
            }
        } catch (cleanupFailure: Exception) {
            failure.addSuppressed(cleanupFailure)
        }
        throw failure
    }
}
