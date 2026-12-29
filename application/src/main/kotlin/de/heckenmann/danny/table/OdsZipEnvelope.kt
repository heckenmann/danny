/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounds a classic ZIP directory before a spreadsheet library allocates an object for every entry. */
internal object OdsZipEnvelope {
    const val MAX_ARCHIVE_BYTES = 16 * 1024 * 1024

    private const val MAX_ENTRIES = 512
    private const val MAX_DIRECTORY_BYTES = 256 * 1024
    private const val MAX_COMMENT_BYTES = 0xffff
    private const val DIRECTORY_END_BYTES = 22
    private const val CENTRAL_HEADER_BYTES = 46
    private const val LOCAL_HEADER_BYTES = 30
    private const val DIRECTORY_END_SIGNATURE = 0x06054b50
    private const val CENTRAL_HEADER_SIGNATURE = 0x02014b50
    private const val LOCAL_HEADER_SIGNATURE = 0x04034b50
    private const val INVALID_ARCHIVE = "Invalid or unsupported spreadsheet archive."

    /** Returns the verified entry count; this checks structure, not the contents of any entry. */
    fun entryCount(
        bytes: ByteArray,
        visitEntry: ((String) -> Unit)? = null,
    ): Int {
        require(bytes.size in DIRECTORY_END_BYTES..MAX_ARCHIVE_BYTES) { "Invalid spreadsheet archive size." }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val end = findDirectoryEnd(buffer)
        val count = buffer.readUnsignedShort(end + 10)
        require(count in 1..MAX_ENTRIES) { "Spreadsheet archive contains an unsupported number of entries." }
        require(
            buffer.readUnsignedShort(end + 4) == 0 &&
                buffer.readUnsignedShort(end + 6) == 0 &&
                buffer.readUnsignedShort(end + 8) == count,
        ) { INVALID_ARCHIVE }

        val directorySize = buffer.readUnsignedInt(end + 12)
        val directoryStart = buffer.readUnsignedInt(end + 16)
        require(
            directorySize in (count * CENTRAL_HEADER_BYTES).toLong()..MAX_DIRECTORY_BYTES.toLong() &&
                directoryStart >= LOCAL_HEADER_BYTES &&
                directoryStart + directorySize == end.toLong(),
        ) { INVALID_ARCHIVE }
        validateDirectory(buffer, directoryStart.toInt(), end, count, visitEntry)
        return count
    }

    private fun findDirectoryEnd(buffer: ByteBuffer): Int {
        val last = buffer.limit() - DIRECTORY_END_BYTES
        val first = (last - MAX_COMMENT_BYTES).coerceAtLeast(0)
        return (last downTo first).firstOrNull { offset ->
            buffer.getInt(offset) == DIRECTORY_END_SIGNATURE &&
                offset + DIRECTORY_END_BYTES + buffer.readUnsignedShort(offset + 20) == buffer.limit()
        } ?: throw IllegalArgumentException(INVALID_ARCHIVE)
    }

    private fun validateDirectory(
        buffer: ByteBuffer,
        start: Int,
        end: Int,
        entries: Int,
        visitEntry: ((String) -> Unit)?,
    ) {
        var offset = start
        repeat(entries) {
            require(offset <= end - CENTRAL_HEADER_BYTES && buffer.getInt(offset) == CENTRAL_HEADER_SIGNATURE) {
                INVALID_ARCHIVE
            }
            val nameSize = buffer.readUnsignedShort(offset + 28)
            val extraSize = buffer.readUnsignedShort(offset + 30)
            val commentSize = buffer.readUnsignedShort(offset + 32)
            val disk = buffer.readUnsignedShort(offset + 34)
            val localStart = buffer.readUnsignedInt(offset + 42)
            require(
                nameSize > 0 &&
                    disk == 0 &&
                    localStart <= (start - LOCAL_HEADER_BYTES).toLong() &&
                    buffer.getInt(localStart.toInt()) == LOCAL_HEADER_SIGNATURE,
            ) { INVALID_ARCHIVE }
            val nameStart = offset + CENTRAL_HEADER_BYTES
            offset = nameStart + nameSize + extraSize + commentSize
            require(offset <= end) { INVALID_ARCHIVE }
            // Package markers are ASCII; do not inflate any member for classification.
            visitEntry?.invoke(String(buffer.array(), nameStart, nameSize, Charsets.US_ASCII))
        }
        require(offset == end) { INVALID_ARCHIVE }
    }

    private fun ByteBuffer.readUnsignedShort(index: Int): Int = getShort(index).toInt() and 0xffff

    private fun ByteBuffer.readUnsignedInt(index: Int): Long = Integer.toUnsignedLong(getInt(index))
}
