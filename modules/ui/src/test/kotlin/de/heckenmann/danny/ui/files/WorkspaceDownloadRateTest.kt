/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Checks that pre-existing bytes, short samples, and stalled transfers don't inflate the displayed rate. */
class WorkspaceDownloadRateTest {
    @Test
    fun `rate is measured and smoothed across forward samples`() {
        val rate = WorkspaceDownloadRate()
        assertNull(rate.sample(60_000, 0))
        assertNull(rate.sample(60_100, 100_000_000))
        assertEquals(2_000L, rate.sample(61_000, 500_000_000))
        assertEquals(2_600L, rate.sample(63_000, 1_000_000_000))
        assertNull(rate.sample(63_000, 2_000_000_000))
    }

    @Test
    fun `byte counter reset and inactivity discard the previous rate`() {
        val rate = WorkspaceDownloadRate()
        assertNull(rate.sample(5_000, 0))
        assertEquals(2_000L, rate.sample(6_000, 500_000_000))
        assertNull(rate.sample(0, 1_000_000_000))
        assertEquals(1_000L, rate.sample(1_000, 2_000_000_000))
        rate.reset()
        assertNull(rate.sample(3_000, 60_000_000_000))
    }

    @Test
    fun `remaining time rounds up and switches units for longer transfers`() {
        assertEquals("2 s left", formatWorkspaceDownloadEta(101, 100))
        assertEquals("2 min left", formatWorkspaceDownloadEta(6_101, 100))
        assertEquals("2 h left", formatWorkspaceDownloadEta(360_001, 100))
    }
}
