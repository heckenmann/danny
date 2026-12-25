/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.MAX_MARKDOWN_IMAGE_BYTES

/** Copies a bounded image snapshot in transport-sized ranges, or returns null before allocating for an oversized image. */
internal fun FileContentRead.readConversationImage(): ByteArray? {
    val size = sizeBytes
    require(size >= 0) { "Invalid image size" }
    if (size > MAX_MARKDOWN_IMAGE_BYTES) return null
    val bytes = ByteArray(size.toInt())
    var offset = 0
    while (offset < bytes.size) {
        val count = minOf(MAX_FILE_CONTENT_RANGE_BYTES, bytes.size - offset)
        val chunk = readRange(offset.toLong(), count)
        require(chunk.isNotEmpty() && chunk.size <= count) { "Invalid image range response" }
        chunk.copyInto(bytes, destinationOffset = offset)
        offset += chunk.size
    }
    return bytes
}
