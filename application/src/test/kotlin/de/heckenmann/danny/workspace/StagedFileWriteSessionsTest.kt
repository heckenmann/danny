/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercises ownership, deadline cleanup, and nonblocking admission to a write session. */
class StagedFileWriteSessionsTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `one owner can finish once and other owners cannot append finish or abort`() {
        val sessions = StagedFileWriteSessions<Long>()
        val id = sessions.begin("first", directory, 1, Files::size)
        assertFailsWith<IllegalStateException> { sessions.append("second", id, 0, byteArrayOf(21)) }
        assertFailsWith<IllegalStateException> { sessions.finish("second", id, null) }
        assertFailsWith<IllegalStateException> { sessions.abort("second", id) }
        assertEquals(1L, sessions.append("first", id, 0, byteArrayOf(21)))
        assertEquals(1L, sessions.finish("first", id, null))
        assertFailsWith<IllegalStateException> { sessions.finish("first", id, null) }
        assertEquals(0L, partialCount())
    }

    @Test
    fun `reaping idle and aborting active sessions safely return capacity`() {
        var clock = 0L
        val sessions = StagedFileWriteSessions<Long>(maximumSessions = 1, idleNanos = 10, nowNanos = { clock })
        val id = sessions.begin("owner", directory, 2, Files::size)
        assertFailsWith<IllegalStateException> { sessions.begin("owner", directory, 1, Files::size) }
        clock = 9
        sessions.append("owner", id, 0, byteArrayOf(21))
        clock = 10
        sessions.reapExpired()
        assertEquals(1L, partialCount())
        clock = 19
        sessions.reapExpired()
        assertEquals(0L, partialCount())
        assertFailsWith<IllegalStateException> { sessions.append("owner", id, 1, byteArrayOf(22)) }
        val replacement = sessions.begin("owner", directory, 0, Files::size)
        sessions.abort("owner", replacement)
        assertEquals(0L, partialCount())
    }

    @Test
    fun `an active publication does not queue reads or block unrelated sessions`() {
        val sessions = StagedFileWriteSessions<Long>(maximumSessions = 2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val id =
            sessions.begin("owner", directory, 0) {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                Files.size(it)
            }
        Executors.newSingleThreadExecutor().use { worker ->
            val finished = worker.submit<Long> { sessions.finish("owner", id, null) }
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                assertFailsWith<IllegalStateException> { sessions.finish("owner", id, null) }
                sessions.reapExpired()
                val other = sessions.begin("owner", directory, 0, Files::size)
                assertEquals(0L, sessions.finish("owner", other, null))
            } finally {
                release.countDown()
            }
            assertEquals(0L, finished.get(5, TimeUnit.SECONDS))
        }
        assertEquals(0L, partialCount())
    }

    @Test
    fun `parallel uploads share capacity and release unused reservation on abort`() {
        var free = 12L
        val sessions = StagedFileWriteSessions<Long>(usableSpace = { free })
        val first = sessions.begin("first", directory, 7, Files::size)
        val blocked = assertFailsWith<StagedFileWriteException> { sessions.begin("second", directory, 6, Files::size) }
        assertEquals(StagedFileWriteFailure.INSUFFICIENT_DISK_SPACE, blocked.reason)
        assertEquals(1L, partialCount())

        sessions.append("first", first, 0, byteArrayOf(21, 22))
        free = 10L
        val second = sessions.begin("second", directory, 5, Files::size)
        assertEquals(2L, partialCount())
        assertFailsWith<StagedFileWriteException> { sessions.begin("third", directory, 1, Files::size) }
        sessions.abort("second", second)
        val replacement = sessions.begin("third", directory, 5, Files::size)
        sessions.abort("first", first)
        sessions.abort("third", replacement)
        assertEquals(0L, partialCount())
    }

    private fun partialCount(): Long = Files.list(directory).use { it.count() }
}
