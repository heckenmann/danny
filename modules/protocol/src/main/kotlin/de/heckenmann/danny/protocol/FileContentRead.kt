/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/** Maximum payload in one positional read across a workspace or directory capability. */
const val MAX_FILE_CONTENT_RANGE_BYTES: Int = 256 * 1024

/** An opaque, owner-scoped read of one stable file revision. No native path crosses this contract. */
interface FileContentRead : AutoCloseable {
    /** Byte count at the time the source was opened. */
    val sizeBytes: Long

    /** Returns up to [maximumBytes] at [offset], or an empty array at end of file. */
    fun readRange(
        offset: Long,
        maximumBytes: Int,
    ): ByteArray
}
