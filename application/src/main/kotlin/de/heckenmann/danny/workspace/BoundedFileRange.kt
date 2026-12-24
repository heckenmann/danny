/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private const val MAX_FILE_RANGE_BYTES = 256 * 1024

/** Reads a bounded range from an already authorized file, without moving the channel's cursor. */
internal fun readBoundedFileRange(
    channel: FileChannel,
    offset: Long,
    length: Int,
): ByteArray {
    require(offset >= 0) { "File range offset must not be negative" }
    require(length in 1..MAX_FILE_RANGE_BYTES) { "File range length must be between 1 and $MAX_FILE_RANGE_BYTES bytes" }
    val observedSize = channel.size()
    if (offset >= observedSize) return ByteArray(0)
    val available = minOf(length.toLong(), observedSize - offset).toInt()
    val destination = ByteBuffer.allocate(available)
    while (destination.hasRemaining()) {
        val read = channel.read(destination, offset + destination.position())
        if (read < 0) break
        if (read == 0) throw IOException("File range read made no progress")
    }
    val bytes = destination.array()
    return if (destination.hasRemaining()) bytes.copyOf(destination.position()) else bytes
}
