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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Covers independent grant queues, subscriber limits, cancellation, and revocation. */
class DirectoryWatchSubscriptionsTest {
    @Test
    fun `index consumer updates removes reconciles and stops on close`() {
        val subscriptions = DirectoryWatchSubscriptions()
        val consumer = assertNotNull(subscriptions.subscribe("grant") { true })
        val files = mutableMapOf<String, String>()
        val index = mutableMapOf<String, String>()

        fun change(
            kind: DirectoryChangeKind,
            path: String? = "notes/a",
        ) {
            val event = DirectoryChangeEvent("grant", path, kind)
            subscriptions.publish(DirectoryWatchDelivery("grant", listOf(event)) { true })
            consumer.poll().forEach { update ->
                val name = update.relativePath
                if (name == null) {
                    index.clear()
                    index.putAll(files)
                } else if (name in files) {
                    index[name] = files.getValue(name)
                } else {
                    index.remove(name)
                }
            }
        }
        consumer.poll()
        files["notes/a"] = "first"
        change(DirectoryChangeKind.CREATED)
        assertEquals(files, index)
        files["notes/a"] = "second"
        change(DirectoryChangeKind.MODIFIED)
        assertEquals(files, index)
        files.clear()
        change(DirectoryChangeKind.DELETED)
        assertTrue(index.isEmpty())
        files["notes/b"] = "recovered"
        change(DirectoryChangeKind.OVERFLOW, null)
        assertEquals(files, index)
        consumer.close()
        files.clear()
        change(DirectoryChangeKind.OVERFLOW, null)
        assertEquals(mapOf("notes/b" to "recovered"), index)
    }

    @Test
    fun `one slow subscriber reconciles without dropping another subscriber's detail`() {
        val subscriptions = DirectoryWatchSubscriptions()
        val fast = assertNotNull(subscriptions.subscribe("grant") { true })
        val slow = assertNotNull(subscriptions.subscribe("grant") { true })
        val unrelated = assertNotNull(subscriptions.subscribe("other") { true })
        listOf(fast, slow, unrelated).forEach { assertEquals(DirectoryChangeKind.OVERFLOW, it.poll().single().kind) }

        repeat(5) { number ->
            val event = DirectoryChangeEvent("grant", "file-$number.txt", DirectoryChangeKind.MODIFIED)
            val delivery = DirectoryWatchDelivery("grant", listOf(event)) { true }
            assertEquals(setOf(fast, slow), subscriptions.publish(delivery).toSet())
            assertEquals(listOf(event), fast.poll())
        }
        assertEquals(DirectoryChangeEvent("grant", null, DirectoryChangeKind.OVERFLOW), slow.poll().single())
        assertTrue(slow.poll().isEmpty())
        assertTrue(unrelated.poll().isEmpty())
    }

    @Test
    fun `cancel and revoked delivery release capacity without retaining detail`() {
        val subscriptions = DirectoryWatchSubscriptions(maximumSubscribers = 2, maximumPerGrant = 1)
        var authorized = true
        assertNull(subscriptions.subscribe("denied") { false })
        val old = assertNotNull(subscriptions.subscribe("grant") { authorized })
        assertNull(subscriptions.subscribe("grant") { true })
        val other = assertNotNull(subscriptions.subscribe("other") { true })
        assertNull(subscriptions.subscribe("third") { true })
        old.poll()

        subscriptions.publish(
            DirectoryWatchDelivery("grant", listOf(DirectoryChangeEvent("grant", "detail.txt", DirectoryChangeKind.MODIFIED))) { true },
        )
        authorized = false
        assertTrue(old.poll().isEmpty())
        val replacement = assertNotNull(subscriptions.subscribe("grant") { true })
        assertEquals(DirectoryChangeKind.OVERFLOW, replacement.poll().single().kind)
        assertTrue(replacement.poll().isEmpty())
        old.close()
        assertNull(subscriptions.subscribe("third") { true })
        other.close()
        other.close()
        assertNotNull(subscriptions.subscribe("third") { true })
    }
}
