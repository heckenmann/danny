/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies the lifecycle state exposed to desktop clients. */
class ApplicationLifecycleTest {
    @Test
    fun `shutdown marks lifecycle as closing`() {
        val lifecycle = ApplicationLifecycle()

        assertFalse(lifecycle.closing)
        lifecycle.beginShutdown()
        assertTrue(lifecycle.closing)
    }
}
