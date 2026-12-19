/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.workspace

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspaceWheelScrollTest {
    @Test
    fun `horizontal wheel delta scrolls the workspace`() {
        assertEquals(12f, workspaceHorizontalScrollDelta(Offset(12f, 4f), shiftPressed = false))
    }

    @Test
    fun `shift and vertical wheel delta scroll the workspace horizontally`() {
        assertEquals(8f, workspaceHorizontalScrollDelta(Offset(0f, 8f), shiftPressed = true))
    }

    @Test
    fun `unmodified vertical wheel delta remains available to panel scrolling`() {
        assertEquals(0f, workspaceHorizontalScrollDelta(Offset(0f, 8f), shiftPressed = false))
    }

    @Test
    fun `back and forward mouse buttons scroll the workspace left and right`() {
        assertEquals(-1f, workspaceHorizontalButtonScrollDelta(backPressed = true, forwardPressed = false))
        assertEquals(1f, workspaceHorizontalButtonScrollDelta(backPressed = false, forwardPressed = true))
    }

    @Test
    fun `ambiguous mouse button state does not scroll the workspace`() {
        assertEquals(0f, workspaceHorizontalButtonScrollDelta(backPressed = false, forwardPressed = false))
        assertEquals(0f, workspaceHorizontalButtonScrollDelta(backPressed = true, forwardPressed = true))
    }
}
