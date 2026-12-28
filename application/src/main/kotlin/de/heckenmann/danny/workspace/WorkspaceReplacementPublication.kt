/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

/** Keeps the old file recoverable until its replacement and metadata have been published. */
internal fun <T> withDisplacedWorkspaceFile(
    destination: Path,
    stagingDirectory: Path,
    resolveDestination: () -> Path,
    publish: (Path) -> T,
): T {
    val original = stagingDirectory.resolve("original")
    recordRecoveryDestination(stagingDirectory, destination.fileName)
    displaceOriginal(destination, original)
    val result =
        try {
            publish(original)
        } catch (failure: Exception) {
            restoreOriginal(resolveDestination, original, destination, failure)
        }
    // Recovery never treats "original" as a disposable transfer partial.
    try {
        Files.delete(original)
    } catch (_: IOException) {
        // The publish callback already committed. Leave the recovery entry rather than reporting a failed publish.
    }
    return result
}

/** Record the original name before displacement; startup cleanup leaves it with any displaced file. */
private fun recordRecoveryDestination(
    directory: Path,
    name: Path,
) {
    val marker = directory.resolve(TEXT_RECOVERY_DESTINATION)
    val bytes = ByteBuffer.wrap(name.toString().encodeToByteArray())
    FileChannel.open(marker, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
        while (bytes.hasRemaining()) channel.write(bytes)
        channel.force(true)
    }
}

private fun displaceOriginal(
    destination: Path,
    backup: Path,
) {
    try {
        Files.move(destination, backup, ATOMIC_MOVE)
    } catch (_: NoSuchFileException) {
        throw missingDocument()
    } catch (_: AtomicMoveNotSupportedException) {
        throw IllegalArgumentException("WRITE_UNAVAILABLE: atomic replacement is unavailable on this filesystem")
    }
}

private fun restoreOriginal(
    resolveDestination: () -> Path,
    original: Path,
    destination: Path,
    failure: Exception,
): Nothing {
    try {
        require(resolveDestination() == destination) { "Document location changed" }
        require(Files.isRegularFile(original, NOFOLLOW_LINKS)) { "Original is not a regular file" }
        Files.createLink(destination, original)
        Files.delete(original)
    } catch (recoveryFailure: Exception) {
        failure.addSuppressed(recoveryFailure)
        throw IllegalArgumentException(
            "WRITE_CONFLICT: original retained for recovery in sibling ${original.parent.fileName}/${original.fileName}",
            failure,
        )
    }
    if (failure is FileAlreadyExistsException) throw createConflict()
    throw failure
}

private fun missingDocument(): IllegalArgumentException = IllegalArgumentException("WRITE_CONFLICT: expected document is unavailable")

private fun createConflict(): IllegalArgumentException =
    IllegalArgumentException("WRITE_CONFLICT: destination already exists; read its current revision or choose a new path")
