/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Tests reauthorization, canonical destination identity, and coordination of Danny writers. */
class TextWriteTargetTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `canonical aliases share the same destination lock`() {
        val directory = Files.createDirectory(root.resolve("real"))
        val alias = root.resolve("alias")
        assumeTrue(runCatching { Files.createSymbolicLink(alias, directory) }.isSuccess)
        val first = TextWriteTarget { directory.resolve("note.txt") }
        val second = TextWriteTarget { alias.resolve("note.txt") }
        assertEquals(first.resolve(), second.resolve())
        val entering = CountDownLatch(1)
        val release = CountDownLatch(1)
        val authorizedCount = AtomicInteger()
        val attempting = CountDownLatch(1)
        val secondTarget =
            TextWriteTarget {
                if (authorizedCount.incrementAndGet() == 1) attempting.countDown()
                alias.resolve("note.txt")
            }
        Executors.newFixedThreadPool(2).use { executor ->
            val left =
                executor.submit {
                    first.withWriteLock {
                        entering.countDown()
                        assertTrue(release.await(10, SECONDS))
                    }
                }
            assertTrue(entering.await(10, SECONDS))
            val right = executor.submit { secondTarget.withWriteLock {} }
            try {
                assertTrue(attempting.await(10, SECONDS))
                assertEquals(1, authorizedCount.get())
            } finally {
                release.countDown()
            }
            left.get(10, SECONDS)
            right.get(10, SECONDS)
            assertEquals(2, authorizedCount.get())
        }
    }

    @Test
    fun `target change between resolution and locking fails closed`() {
        val accesses = AtomicInteger()
        val target = TextWriteTarget { root.resolve("note-${accesses.incrementAndGet()}.txt") }
        assertFailsWith<IllegalArgumentException> { target.withWriteLock { error("Unexpected mutation") } }
    }

    @Test
    fun `final component symbolic link is not a writable destination`() {
        val existing = Files.writeString(root.resolve("real.txt"), "original")
        val alias = root.resolve("alias.txt")
        assumeTrue(runCatching { Files.createSymbolicLink(alias, existing) }.isSuccess)
        assertFailsWith<IllegalArgumentException> { TextWriteTarget { alias }.withWriteLock { error("Unexpected mutation") } }
        assertEquals("original", Files.readString(existing))
    }
}
