/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.directories

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers targeted refreshes for an already open directory in a grant. */
class GrantedDirectoryRefreshTest {
    @Test
    fun `updates only children current folder and ancestors in the matching grant`() {
        fun event(path: String) = DirectoryChangeEvent("grant", path, DirectoryChangeKind.MODIFIED)
        assertTrue(event("docs/current/new.txt").affectsDirectory("grant", "docs/current"))
        assertTrue(event("docs/current").affectsDirectory("grant", "docs/current"))
        assertTrue(event("docs").affectsDirectory("grant", "docs/current"))
        assertFalse(event("docs/current/nested/new.txt").affectsDirectory("grant", "docs/current"))
        assertFalse(event("docs/currents/new.txt").affectsDirectory("grant", "docs/current"))
        assertFalse(event("docs/current/new.txt").affectsDirectory("other", "docs/current"))
        assertTrue(event("docs").affectsDirectory("grant", ""))
        assertFalse(event("docs/current").affectsDirectory("grant", ""))
    }

    @Test
    fun `overflow refreshes one grant regardless of selected depth`() {
        val overflow = DirectoryChangeEvent("grant", null, DirectoryChangeKind.OVERFLOW)
        assertTrue(overflow.affectsDirectory("grant", ""))
        assertTrue(overflow.affectsDirectory("grant", "folder/nested"))
        assertFalse(overflow.affectsDirectory("other", "folder/nested"))
    }
}
