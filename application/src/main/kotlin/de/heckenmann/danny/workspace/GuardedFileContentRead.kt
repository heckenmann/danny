/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES

/** Rechecks the same capability or grant both before and after each bounded request. */
internal fun guardFileContentRead(
    authorize: () -> Unit,
    open: () -> FileContentRead,
): FileContentRead {
    authorize()
    val source = open()
    val size =
        try {
            source.sizeBytes.also {
                authorize()
                require(it >= 0) { "Invalid file size" }
            }
        } catch (failure: Exception) {
            try {
                source.close()
            } catch (cleanupFailure: Exception) {
                if (cleanupFailure !== failure) failure.addSuppressed(cleanupFailure)
            }
            throw failure
        }
    return object : FileContentRead {
        private var closed = false
        override val sizeBytes = size

        @Synchronized
        override fun readRange(
            offset: Long,
            maximumBytes: Int,
        ): ByteArray {
            check(!closed) { "File read has been closed" }
            require(offset >= 0 && maximumBytes in 1..MAX_FILE_CONTENT_RANGE_BYTES) { "Invalid file range" }
            try {
                authorize()
                val remaining = (sizeBytes - offset).coerceAtLeast(0)
                val requested = minOf(remaining, maximumBytes.toLong()).toInt()
                val bytes = source.readRange(offset, if (requested == 0) 1 else requested)
                authorize()
                require(bytes.size <= requested && (requested == 0 || bytes.isNotEmpty())) {
                    "Invalid response for the requested file range"
                }
                return bytes
            } catch (failure: Exception) {
                try {
                    close()
                } catch (cleanupFailure: Exception) {
                    if (cleanupFailure !== failure) failure.addSuppressed(cleanupFailure)
                }
                throw failure
            }
        }

        @Synchronized
        override fun close() {
            if (closed) return
            closed = true
            source.close()
        }
    }
}

/** Materializes only an operation-bounded prefix, regardless of the owning file's total size. */
internal fun FileContentRead.readPrefix(maximumBytes: Int): ByteArray {
    require(maximumBytes in 1..(4 * MAX_FILE_CONTENT_RANGE_BYTES)) { "Invalid file prefix limit" }
    return readRangeBytes(minOf(sizeBytes, maximumBytes.toLong()).toInt())
}

/** Reads a complete snapshot only when its pinned size fits the operation limit. */
internal fun FileContentRead.readCompleteBytes(maximumBytes: Long): ByteArray {
    require(maximumBytes in 1 until Int.MAX_VALUE.toLong()) { "Invalid complete file read limit" }
    val size = sizeBytes
    require(size >= 0) { "Invalid file size" }
    require(size <= maximumBytes) { "File exceeds the $maximumBytes-byte limit for this operation" }
    return readRangeBytes(size.toInt())
}

private fun FileContentRead.readRangeBytes(size: Int): ByteArray {
    val prefix = ByteArray(size)
    var offset = 0
    while (offset < prefix.size) {
        val requested = minOf(MAX_FILE_CONTENT_RANGE_BYTES, prefix.size - offset)
        val chunk = readRange(offset.toLong(), requested)
        require(chunk.isNotEmpty() && chunk.size <= requested) { "Invalid response for the requested file range" }
        chunk.copyInto(prefix, destinationOffset = offset)
        offset += chunk.size
    }
    return prefix
}
