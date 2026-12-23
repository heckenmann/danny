/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_CANVAS_SVG_IMPORT_BYTES
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFilePort
import de.heckenmann.danny.protocol.WorkspaceFileRead
import java.io.Closeable

/** Reads a selected workspace SVG using the same byte budget as the native Canvas picker. */
internal fun WorkspaceFilePort.readSvgForCanvas(fileId: String): String =
    readSvgForCanvas(
        { openFileRead(fileId) },
        ::readFileRange,
        ::closeFileRead,
    )

/** Validates the read revision and releases the ticket even when the file is rejected. */
internal fun readSvgForCanvas(
    open: () -> WorkspaceFileRead,
    read: (String, Long, Int) -> ByteArray,
    close: (String) -> Unit,
): String {
    val ticket = open()
    Closeable { close(ticket.sessionId) }.use {
        require(ticket.sizeBytes >= 0) { "Invalid workspace file size." }
        require(ticket.sizeBytes <= MAX_CANVAS_SVG_IMPORT_BYTES) { "SVG input exceeds the 1 MiB limit." }
        val bytes = ByteArray(ticket.sizeBytes.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val requested = minOf(MAX_FILE_CONTENT_RANGE_BYTES, bytes.size - offset)
            val chunk = read(ticket.sessionId, offset.toLong(), requested)
            check(chunk.isNotEmpty() && chunk.size <= requested) { "Invalid workspace SVG range." }
            chunk.copyInto(bytes, offset)
            offset += chunk.size
        }
        check(read(ticket.sessionId, offset.toLong(), 1).isEmpty()) { "Workspace SVG changed during import." }
        return bytes.decodeToString()
    }
}
