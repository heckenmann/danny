/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import de.heckenmann.danny.protocol.MAX_CANVAS_SVG_IMPORT_BYTES
import de.heckenmann.danny.protocol.MAX_FILE_CONTENT_RANGE_BYTES
import de.heckenmann.danny.protocol.WorkspaceFileRead
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Covers bounded positional reads and ticket cleanup for Files panel SVG import. */
class WorkspaceSvgPreviewTest {
    @Test
    fun `reads several ranges and checks EOF before returning decoded text`() {
        val source = "<svg>" + "ä".repeat(MAX_FILE_CONTENT_RANGE_BYTES / 2) + "</svg>"
        val bytes = source.encodeToByteArray()
        val requests = mutableListOf<Int>()
        var closed = false
        val result =
            readSvgForCanvas(
                open = { WorkspaceFileRead("ticket", bytes.size.toLong()) },
                read = { ticket, offset, maximum ->
                    assertEquals("ticket", ticket)
                    requests += maximum
                    bytes.copyOfRange(offset.toInt(), minOf(bytes.size, offset.toInt() + maximum))
                },
                close = { closed = true },
            )
        assertEquals(source, result)
        assertEquals(listOf(MAX_FILE_CONTENT_RANGE_BYTES, 11, 1), requests)
        assertTrue(closed)
    }

    @Test
    fun `rejects an oversized file without transferring content and closes its ticket`() {
        var closed = false
        assertFailsWith<IllegalArgumentException> {
            readSvgForCanvas(
                open = { WorkspaceFileRead("ticket", MAX_CANVAS_SVG_IMPORT_BYTES.toLong() + 1) },
                read = { _, _, _ -> error("The oversized file must not be read") },
                close = { closed = true },
            )
        }
        assertTrue(closed)
    }

    @Test
    fun `rejects early EOF and closes the ticket`() {
        var closed = false
        assertFailsWith<IllegalStateException> {
            readSvgForCanvas(
                open = { WorkspaceFileRead("ticket", 20) },
                read = { _, _, _ -> byteArrayOf() },
                close = { closed = true },
            )
        }
        assertTrue(closed)
    }
}
