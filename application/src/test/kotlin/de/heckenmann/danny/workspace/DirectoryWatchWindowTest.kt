/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DirectoryWatchWindowTest {
    @Test
    fun `duplicates do not use capacity or postpone the first deadline`() {
        val window = DirectoryWatchWindow<String>(delayNanos = 10, capacity = 2)
        assertNull(window.drainIfReady(0))
        window.record("a", 1)
        window.record("b", 9)
        window.record("a", 10)
        assertNull(window.drainIfReady(10))
        assertEquals(
            DirectoryWatchInvalidation.Paths(mapOf("a" to DirectoryChangeKind.MODIFIED, "b" to DirectoryChangeKind.MODIFIED)),
            window.drainIfReady(11),
        )
        assertNull(window.drainIfReady(100))
    }

    @Test
    fun `local overflow emits one resync and does not suppress later batches`() {
        val window = DirectoryWatchWindow<String>(delayNanos = 10, capacity = 1)
        window.record("a", 0)
        window.record("b", 4)
        window.record("c", 9)
        assertEquals(DirectoryWatchInvalidation.Resync, window.drainIfReady(10))
        window.record("c", 11)
        assertNull(window.drainIfReady(20))
        assertEquals(DirectoryWatchInvalidation.Paths(mapOf("c" to DirectoryChangeKind.MODIFIED)), window.drainIfReady(21))
    }

    @Test
    fun `native overflow can start a batch and wins over later path detail`() {
        val window = DirectoryWatchWindow<String>(delayNanos = 10, capacity = 4)
        window.recordOverflow(3)
        window.record("a", 4)
        window.recordOverflow(12)
        assertEquals(DirectoryWatchInvalidation.Resync, window.drainIfReady(13))
        assertNull(window.drainIfReady(20))
    }

    @Test
    fun `monotonic clock wraparound does not break the fixed window`() {
        val window = DirectoryWatchWindow<String>(delayNanos = 10, capacity = 2)
        window.record("a", Long.MAX_VALUE - 4)
        assertNull(window.drainIfReady(Long.MIN_VALUE + 4))
        assertEquals(DirectoryWatchInvalidation.Paths(mapOf("a" to DirectoryChangeKind.MODIFIED)), window.drainIfReady(Long.MIN_VALUE + 5))
    }

    @Test
    fun `a delete dominates pending modifies but a recreation is reported`() {
        val window = DirectoryWatchWindow<String>(delayNanos = 10, capacity = 2)
        window.record("a", 0)
        window.record("a", 1, DirectoryChangeKind.DELETED)
        window.record("a", 2)
        window.record("b", 3, DirectoryChangeKind.CREATED)
        window.record("b", 4)
        assertEquals(
            DirectoryWatchInvalidation.Paths(mapOf("a" to DirectoryChangeKind.DELETED, "b" to DirectoryChangeKind.CREATED)),
            window.drainIfReady(10),
        )
        window.record("a", 11, DirectoryChangeKind.DELETED)
        window.record("a", 12, DirectoryChangeKind.CREATED)
        assertEquals(DirectoryWatchInvalidation.Paths(mapOf("a" to DirectoryChangeKind.CREATED)), window.drainIfReady(21))
    }

    @Test
    fun `event path cannot be absolute or traverse a parent on any receiving platform`() {
        for (invalid in listOf("/etc", "a/../b", "C:/file", "a\\b", "a//b", "a/.", "a/")) {
            assertFailsWith<IllegalArgumentException>(invalid) {
                DirectoryChangeEvent("grant", invalid, DirectoryChangeKind.CREATED)
            }
        }
        assertFailsWith<IllegalArgumentException> { DirectoryChangeEvent("grant", null, DirectoryChangeKind.CREATED) }
        assertFailsWith<IllegalArgumentException> { DirectoryChangeEvent("grant", "a", DirectoryChangeKind.OVERFLOW) }
        assertEquals("a/b", DirectoryChangeEvent("grant", "a/b", DirectoryChangeKind.MODIFIED).relativePath)
        assertNull(DirectoryChangeEvent("grant", null, DirectoryChangeKind.OVERFLOW).relativePath)
    }
}
