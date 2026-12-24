/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.Objects

internal const val MAX_WORKSPACE_SEARCH_QUERY_CHARS = 4_096

/** Buffers only one range while allowing the JVM decoder to preserve UTF-8 state between reads. */
internal class RangeTextInput(
    private val source: FileContentRead,
) : InputStream() {
    private var nextOffset = 0L
    private var buffer = ByteArray(0)
    private var index = 0

    override fun read(): Int {
        if (!ensureReadable()) return -1
        return buffer[index++].toInt() and 0xff
    }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        Objects.checkFromIndexSize(offset, length, bytes.size)
        if (length == 0) return 0
        if (!ensureReadable()) return -1
        val count = minOf(length, buffer.size - index)
        buffer.copyInto(bytes, offset, index, index + count)
        index += count
        return count
    }

    private fun ensureReadable(): Boolean {
        if (index < buffer.size) return true
        if (nextOffset >= source.sizeBytes) return false
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Workspace search cancelled.")
        val requested = minOf(MAX_FILE_CONTENT_RANGE_BYTES.toLong(), source.sizeBytes - nextOffset).toInt()
        buffer = source.readRange(nextOffset, requested)
        check(buffer.isNotEmpty() && buffer.size <= requested) { "Invalid file content range during workspace search" }
        nextOffset += buffer.size
        index = 0
        return true
    }
}
