/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFileRead
import java.io.Closeable

/** Reads a preview through a revision-bound session and rejects oversized input before allocation. */
internal fun readBoundedWorkspaceContent(
    open: () -> WorkspaceFileRead,
    read: (String, Long, Int) -> ByteArray,
    close: (String) -> Unit,
    maximumBytes: Int,
    oversizeMessage: String,
    checkActive: () -> Unit = {},
): ByteArray {
    checkActive()
    val ticket = open()
    Closeable { close(ticket.sessionId) }.use {
        require(ticket.sizeBytes >= 0) { "Invalid workspace file size." }
        require(ticket.sizeBytes <= maximumBytes) { oversizeMessage }
        val bytes = ByteArray(ticket.sizeBytes.toInt())
        var offset = 0
        while (offset < bytes.size) {
            checkActive()
            val requested = minOf(MAX_FILE_CONTENT_RANGE_BYTES, bytes.size - offset)
            val chunk = read(ticket.sessionId, offset.toLong(), requested)
            check(chunk.isNotEmpty() && chunk.size <= requested) { "Invalid workspace preview range." }
            chunk.copyInto(bytes, offset)
            offset += chunk.size
        }
        checkActive()
        check(read(ticket.sessionId, offset.toLong(), 1).isEmpty()) { "Workspace file changed during preview." }
        return bytes
    }
}
