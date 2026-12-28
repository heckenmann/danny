/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.MAX_WORKSPACE_UPLOAD_CHUNK_BYTES
import java.io.InterruptedIOException
import java.nio.file.Path

/** Copies one pinned source revision in bounded chunks before publishing a new destination. */
internal fun <T> copyLocalFileStaged(
    resolveSource: () -> Path,
    resolveTarget: () -> Path,
    persist: (Path, Long, ByteArray) -> T,
): T =
    stageLocalFileCopy(resolveSource, resolveTarget) { partial, target, size, digest ->
        publishStagedWorkspaceFile(partial, target) { persist(it, size, digest) }
    }

/** Provides the fully copied source revision to the destination publisher. */
internal fun <T> stageLocalFileCopy(
    resolveSource: () -> Path,
    resolveTarget: () -> Path,
    publish: (partial: Path, target: Path, size: Long, digest: ByteArray) -> T,
): T {
    checkLocalCopyCancellation()
    val sourcePath = resolveSource()
    val source =
        LocalFileRangeSource {
            resolveSource().also { if (it != sourcePath) throw FileRangeSourceChanged() }
        }
    val revision = source.stat()
    val target = resolveTarget()
    return StagedFileWrite.open(requireNotNull(target.parent), revision.size).use { staged ->
        var offset = 0L
        while (offset < revision.size) {
            checkLocalCopyCancellation()
            val length = minOf(revision.size - offset, localCopyChunkBytes.toLong()).toInt()
            val bytes = source.read(revision, offset, length)
            offset = staged.append(offset, bytes)
        }
        staged.finishWithDigest(null) { partial, digest ->
            require(resolveTarget() == target) { "The destination changed during the operation" }
            checkLocalCopyCancellation()
            if (source.stat() != revision) throw FileRangeSourceChanged()
            checkLocalCopyCancellation()
            publish(partial, target, revision.size, digest)
        }
    }
}

private val localCopyChunkBytes = minOf(MAX_FILE_CONTENT_RANGE_BYTES, MAX_WORKSPACE_UPLOAD_CHUNK_BYTES)

/** Stops a cancelled transfer before authorization or any filesystem work. */
internal fun checkLocalCopyCancellation() {
    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("File copy cancelled")
}
