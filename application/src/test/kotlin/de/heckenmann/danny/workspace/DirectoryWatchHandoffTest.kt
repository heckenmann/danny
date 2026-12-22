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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DirectoryWatchHandoffTest {
    @Test
    fun replacementInvalidatesOldProducerConsumerAndCleanup() {
        val handoff = DirectoryWatchHandoff()
        val previous = assertNotNull(handoff.bind("one"))
        handoff.drain(previous)
        handoff.offer(previous, listOf(event("one", "old")))
        val current = assertNotNull(handoff.bind("one"))
        assertFalse(handoff.isCurrent(previous))
        assertFalse(handoff.offer(previous, listOf(event("one", "late"))))
        assertTrue(handoff.drain(previous).isEmpty())
        handoff.unbind(previous)
        assertTrue(handoff.isCurrent(current))
        assertEquals(listOf(resync("one")), handoff.drain(current))
    }

    @Test
    fun slowConsumerReceivesOneResyncWithoutSuppressingLaterChanges() {
        val handoff = DirectoryWatchHandoff(pathLimit = 1)
        val generation = assertNotNull(handoff.bind("one"))
        handoff.drain(generation)
        assertTrue(handoff.offer(generation, listOf(event("one", "a"))))
        assertTrue(handoff.offer(generation, listOf(event("one", "b"))))
        assertTrue(handoff.offer(generation, listOf(event("one", "c"))))
        assertEquals(listOf(resync("one")), handoff.drain(generation))
        assertTrue(handoff.drain(generation).isEmpty())
        val after = event("one", "after")
        assertTrue(handoff.offer(generation, listOf(after)))
        assertEquals(listOf(after), handoff.drain(generation))
    }

    @Test
    fun mixedGrantsAreRejectedWithoutLeakingAnEvent() {
        val handoff = DirectoryWatchHandoff(grantLimit = 1)
        val first = assertNotNull(handoff.bind("one"))
        handoff.drain(first)
        assertNull(handoff.bind("two"))
        assertFalse(handoff.offer(first, listOf(event("one", "visible"), event("two", "foreign"))))
        assertTrue(handoff.drain(first).isEmpty())
        handoff.unbind(first)
        assertNotNull(handoff.bind("two"))
        assertFalse(handoff.offer(first, listOf(event("one", "late"))))
    }

    private fun event(
        grant: String,
        path: String,
    ): DirectoryChangeEvent = DirectoryChangeEvent(grant, path, DirectoryChangeKind.MODIFIED)

    private fun resync(grant: String): DirectoryChangeEvent = DirectoryChangeEvent(grant, null, DirectoryChangeKind.OVERFLOW)
}
