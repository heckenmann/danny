/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import kotlin.test.Test
import kotlin.test.assertNotNull

/** Protects the dedicated desktop entry point from accidental removal. */
class DesktopMainTest {
    @Test
    fun `desktop main is available`() {
        assertNotNull(DesktopMain::class.java.getMethod("main", Array<String>::class.java))
    }

    @Test
    fun `desktop runtime contains queued message source`() {
        assertNotNull(Class.forName("de.heckenmann.danny.ui.conversation.queue.QueuedMessageSource"))
    }
}
