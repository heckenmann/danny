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
import kotlin.test.assertTrue

/** Covers backpressure, coalesced wakeups and authorization at the transport drain. */
class DirectoryWatchDrainTest {
    @Test
    fun `readiness resumes a paused drain without losing or duplicating notifications`() {
        val registry = DirectoryWatchSubscriptions()
        val subscription = assertNotNull(registry.subscribe("grant") { true })
        val tasks = ArrayDeque<Runnable>()
        val emitted = mutableListOf<DirectoryChangeEvent>()
        var ready = false
        val drain =
            DirectoryWatchDrain(subscription, { tasks.addLast(it) }, { ready }, {
                emitted.addAll(it)
                ready = false
            }, { error("Unexpected termination") })
        val event = DirectoryChangeEvent("grant", "file.txt", DirectoryChangeKind.MODIFIED)
        registry.publish(DirectoryWatchDelivery("grant", listOf(event)) { true })
        repeat(5) { drain.requestDrain() }
        assertEquals(1, tasks.size)
        tasks.removeFirst().run()
        assertTrue(emitted.isEmpty())

        ready = true
        drain.requestDrain()
        tasks.removeFirst().run()
        assertEquals(listOf(DirectoryChangeKind.OVERFLOW), emitted.map { it.kind })

        ready = true
        drain.requestDrain()
        tasks.removeFirst().run()
        assertEquals(event, emitted.last())
        assertEquals(2, emitted.size)
    }

    @Test
    fun `revocation releases capacity even when the transport is not ready`() {
        val registry = DirectoryWatchSubscriptions(maximumPerGrant = 1)
        var authorized = true
        val subscription = assertNotNull(registry.subscribe("grant") { authorized })
        val tasks = ArrayDeque<Runnable>()
        val emitted = mutableListOf<DirectoryChangeEvent>()
        var finished = false
        val drain =
            DirectoryWatchDrain(subscription, { tasks.addLast(it) }, { false }, { emitted.addAll(it) }, {
                assertEquals(null, it)
                finished = true
            })

        drain.requestDrain()
        authorized = false
        tasks.removeFirst().run()
        assertTrue(finished)
        assertTrue(emitted.isEmpty())
        assertNotNull(registry.subscribe("grant") { true })
        drain.requestDrain()
        assertTrue(tasks.isEmpty())
    }
}
