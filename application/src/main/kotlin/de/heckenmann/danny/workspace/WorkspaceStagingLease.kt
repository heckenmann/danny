/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.ConcurrentHashMap

private const val STAGING_PREFIX = ".danny-workspace-staging-v1-"
private const val LEASE_NAME = ".lease"
internal const val TEXT_RECOVERY_DESTINATION = ".text-recovery-destination"
private const val MAX_STAGING_ENTRIES = 64
private const val MAX_STAGING_CANDIDATES = 128
private val leaseMarker = "Danny workspace staging v1\n".encodeToByteArray()
private val stagingName = Regex("$STAGING_PREFIX[0-9]+")

// Some platforms release a process lock when any descriptor for the same file closes.
private val liveDirectories = ConcurrentHashMap.newKeySet<Path>()
private val partialName = Regex("\\.danny-transfer-[0-9]+\\.part")

/** Keeps a staging directory leased for its entire life; creation never adopts existing data. */
internal class WorkspaceStagingLease private constructor(
    val directory: Path,
    private val heldLock: FileLock,
) : Closeable {
    @Synchronized
    override fun close() {
        if (!heldLock.isValid) return
        val removable =
            try {
                heldLock.channel().use { removeRecognizedPartials(directory) }
            } finally {
                liveDirectories.remove(directory)
            }
        if (removable) removeEmptyLease(directory)
    }

    companion object {
        @Synchronized
        fun create(dataRoot: Path): WorkspaceStagingLease {
            val directory = Files.createTempDirectory(dataRoot.toRealPath(), STAGING_PREFIX)
            val marker = directory.resolve(LEASE_NAME)
            val channel = FileChannel.open(marker, CREATE_NEW, READ, WRITE, NOFOLLOW_LINKS)
            try {
                // A scanner can only trust a complete marker written under the OS lock.
                // Keep the lock held by retaining the channel until all writes and publications are done.
                val lock = channel.lock()
                val contents = ByteBuffer.wrap(leaseMarker)
                while (contents.hasRemaining()) channel.write(contents)
                channel.force(true)
                liveDirectories.add(directory)
                return WorkspaceStagingLease(directory, lock)
            } catch (failure: Exception) {
                try {
                    channel.close()
                } catch (cleanupFailure: IOException) {
                    failure.addSuppressed(cleanupFailure)
                }
                throw failure
            }
        }

        /** Reclaims only this version's recognized partials from directories with no live OS lease. */
        @Synchronized
        fun recoverAbandoned(
            dataRoot: Path,
            onCleanupFailure: () -> Unit,
        ) {
            Files.newDirectoryStream(dataRoot.toRealPath(), "$STAGING_PREFIX*").use { candidates ->
                candidates.asSequence().take(MAX_STAGING_CANDIDATES).forEach { directory ->
                    try {
                        recoverDirectory(directory)
                    } catch (_: IOException) {
                        onCleanupFailure()
                    }
                }
            }
        }
    }
}

private fun recoverDirectory(directory: Path) {
    if (directory in liveDirectories || !stagingName.matches(directory.fileName.toString())) return
    if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) return
    val marker = directory.resolve(LEASE_NAME)
    if (!Files.isRegularFile(marker, NOFOLLOW_LINKS)) return
    val removable =
        FileChannel.open(marker, READ, WRITE, NOFOLLOW_LINKS).use { channel ->
            val lock =
                try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                } ?: return
            lock.use {
                if (!hasValidMarker(channel)) return
                removeRecognizedPartials(directory)
            }
        }
    if (removable) removeEmptyLease(directory)
}

private fun hasValidMarker(channel: FileChannel): Boolean {
    val markerBytes = ByteBuffer.allocate(leaseMarker.size + 1)
    while (markerBytes.hasRemaining()) {
        if (channel.read(markerBytes) <= 0) break
    }
    return markerBytes.position() == leaseMarker.size &&
        markerBytes.array().copyOf(leaseMarker.size).contentEquals(leaseMarker)
}

private fun removeRecognizedPartials(directory: Path): Boolean {
    val entries =
        Files.newDirectoryStream(directory).use { stream ->
            stream
                .asSequence()
                .filterNot { it.fileName.toString() == LEASE_NAME }
                .take(MAX_STAGING_ENTRIES + 1)
                .toList()
        }
    if (entries.size > MAX_STAGING_ENTRIES ||
        entries.any {
            val name = it.fileName.toString()
            (!partialName.matches(name) && name != TEXT_RECOVERY_DESTINATION) || !Files.isRegularFile(it, NOFOLLOW_LINKS)
        }
    ) {
        return false
    }
    entries.forEach(Files::deleteIfExists)
    return true
}

private fun removeEmptyLease(directory: Path) {
    Files.deleteIfExists(directory.resolve(LEASE_NAME))
    Files.deleteIfExists(directory)
}
