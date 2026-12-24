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
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerDirectoryWatchWorkersTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun replacementAndExplicitStopDiscardPriorWork() {
        val root = temp.toRealPath()
        val handoff = DirectoryWatchHandoff()
        val workers = ServerDirectoryWatchWorkers(handoff)
        workers.use {
            val previous = assertNotNull(workers.start("grant", root) { true })
            val current = assertNotNull(workers.start("grant", root) { true })
            assertFalse(handoff.isCurrent(previous))
            awaitCreated(handoff, current, root)
            workers.stop("grant")
            assertFalse(handoff.isCurrent(current))
            assertTrue(handoff.drain(current).isEmpty())
            assertNotNull(workers.start("grant", root) { true })
        }
        assertNull(workers.start("grant", root) { true })
    }

    @Test
    fun workerThatFinishesDuringSubmissionIsRemovedFromTheHandoff() {
        val handoff = DirectoryWatchHandoff()
        val executor = DirectExecutorService()
        val workers = ServerDirectoryWatchWorkers(handoff, executor)
        val authorizationChecks = AtomicInteger()

        workers.use {
            val generation =
                assertNotNull(
                    workers.start("grant", temp.toRealPath()) {
                        authorizationChecks.getAndIncrement() == 0
                    },
                )

            assertFalse(handoff.isCurrent(generation))
            assertTrue(handoff.drain(generation).isEmpty())
        }
    }

    private fun awaitCreated(
        handoff: DirectoryWatchHandoff,
        generation: DirectoryWatchHandoff.Generation,
        root: Path,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        val marker = root.resolve("file")
        while (System.nanoTime() - deadline < 0) {
            if (handoff.drain(generation).any { it.relativePath == "file" }) return
            Files.writeString(marker, "changed")
            TimeUnit.MILLISECONDS.sleep(50)
        }
        error("Worker did not deliver a marker event")
    }

    private class DirectExecutorService : AbstractExecutorService() {
        private var stopped = false

        override fun shutdown() {
            stopped = true
        }

        override fun shutdownNow(): MutableList<Runnable> {
            stopped = true
            return mutableListOf()
        }

        override fun isShutdown(): Boolean = stopped

        override fun isTerminated(): Boolean = stopped

        override fun awaitTermination(
            timeout: Long,
            unit: TimeUnit,
        ): Boolean = stopped

        override fun execute(command: Runnable) {
            check(!stopped)
            command.run()
        }
    }
}
