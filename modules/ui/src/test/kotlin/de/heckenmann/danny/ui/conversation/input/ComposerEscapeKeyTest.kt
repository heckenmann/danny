/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.input

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers held-key and IME priority independently of any Compose window or panel. */
class ComposerEscapeKeyTest {
    @Test
    fun `a held Escape does not cancel the next request and active IME composition takes priority`() {
        val key = ComposerEscapeKey()
        var calls = 0
        val cancel = {
            calls++
            true
        }

        key.observePress()
        assertFalse(key.dispatchPress(reserved = true, onEscape = cancel))
        key.observePress()
        assertFalse(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(0, calls)

        // A different control consumes the initial press; changing focus does not make its repeat fresh.
        key.observePress()
        key.observePress()
        assertFalse(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(0, calls)

        key.observePress()
        assertTrue(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observePress()
        assertTrue(key.dispatchPress(reserved = false, onEscape = cancel))
        key.observeRelease()
        assertEquals(1, calls)
    }
}
