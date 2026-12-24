/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers reconciliation, per-scope backpressure, stale events, and cancellation. */
class DirectoryWatchMailboxTest {
    @Test
    fun `initial reconciliation precedes changed detail and unrelated scopes are ignored`() {
        DirectoryWatchMailbox("grant", { true }).use { mailbox ->
            assertFalse(mailbox.offer(delivery("intruder.txt", grant = "other")))
            assertTrue(mailbox.offer(delivery("new.txt")))
            assertEquals(DirectoryChangeKind.OVERFLOW, mailbox.poll().single().kind)
            assertEquals("new.txt", mailbox.poll().single().relativePath)
            assertTrue(mailbox.poll().isEmpty())
        }
    }

    @Test
    fun `a flooded subscriber reconciles only a current generation`() {
        var oldOwnerLive = true
        DirectoryWatchMailbox("grant", { true }, maximumPending = 1).use { mailbox ->
            mailbox.poll() // Initial listing.
            assertTrue(mailbox.offer(delivery("old-a.txt") { oldOwnerLive }))
            assertTrue(mailbox.offer(delivery("old-b.txt") { oldOwnerLive }))
            oldOwnerLive = false
            assertTrue(mailbox.poll().isEmpty())

            assertTrue(mailbox.offer(delivery("live-a.txt")))
            assertTrue(mailbox.offer(delivery("live-b.txt")))
            assertEquals(DirectoryChangeKind.OVERFLOW, mailbox.poll().single().kind)
            assertTrue(mailbox.poll().isEmpty())
        }
    }

    @Test
    fun `subscriber revocation clears detail permanently`() {
        var authorized = true
        val mailbox = DirectoryWatchMailbox("grant", { authorized })
        mailbox.poll()
        assertTrue(mailbox.offer(delivery("private.txt")))
        authorized = false
        assertTrue(mailbox.poll().isEmpty())
        authorized = true
        assertFalse(mailbox.offer(delivery("later.txt")))
        assertTrue(mailbox.poll().isEmpty())
    }

    private fun delivery(
        path: String,
        grant: String = "grant",
        current: () -> Boolean = { true },
    ): DirectoryWatchDelivery =
        DirectoryWatchDelivery(grant, listOf(DirectoryChangeEvent(grant, path, DirectoryChangeKind.MODIFIED)), current)
}
