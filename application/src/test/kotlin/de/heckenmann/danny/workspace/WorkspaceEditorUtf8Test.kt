/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Covers byte limits, malformed text, and previews cut within a Unicode code point. */
class WorkspaceEditorUtf8Test {
    @Test
    fun `a bounded preview does not split a multibyte character`() {
        val bytes = "a🙂".encodeToByteArray().copyOf(3)
        assertEquals("a", decodeWorkspaceEditorText(bytes, truncated = true))
        assertFailsWith<IllegalArgumentException> { decodeWorkspaceEditorText(bytes, truncated = false) }
    }

    @Test
    fun `a preview only tolerates an incomplete suffix not corrupt input`() {
        val invalid = byteArrayOf(0xc0.toByte(), 0x80.toByte())
        assertFailsWith<IllegalArgumentException> { decodeWorkspaceEditorText(invalid, truncated = true) }
        assertFailsWith<IllegalArgumentException> { decodeWorkspaceEditorText(byteArrayOf(0), truncated = false) }
        assertEquals("a\r\n🙂", decodeWorkspaceEditorText("a\r\n🙂".encodeToByteArray(), truncated = false))
    }

    @Test
    fun `saving validates the actual byte limit and rejects lossy input`() {
        validateWorkspaceEditorInput("a🙂", maximumBytes = 5)
        validateWorkspaceEditorInput("", maximumBytes = 1)
        assertFailsWith<IllegalArgumentException> { validateWorkspaceEditorInput("a🙂", maximumBytes = 4) }
        assertFailsWith<IllegalArgumentException> { validateWorkspaceEditorInput("a\u0000", maximumBytes = 5) }
        assertFailsWith<IllegalArgumentException> { validateWorkspaceEditorInput("\ud800", maximumBytes = 5) }
    }
}
