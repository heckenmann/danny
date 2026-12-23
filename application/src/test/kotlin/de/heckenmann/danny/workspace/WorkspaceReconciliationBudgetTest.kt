/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.error.WorkspaceFileException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A bounded implicit list cannot pretend to reconcile a bigger tree. */
class WorkspaceReconciliationBudgetTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `explicit sync provides a full snapshot when automatic work is limited`() {
        val store = FakeWorkspaceFileStore()
        var now = 0L
        var notifications = 0
        val sync =
            WorkspaceFileSyncOperations(
                store,
                { root },
                WorkspaceMimeTypeDetector(),
                { _, _, _, _, _ -> notifications++ },
                automaticBudget = { WorkspaceReconciliationBudget(entriesRemaining = 1) },
                nanoTime = { now },
            )
        Files.writeString(root.resolve("one.txt"), "one")
        Files.writeString(root.resolve("two.txt"), "two")

        val problem = assertFailsWith<WorkspaceFileException> { sync.listFreshFiles() }
        assertTrue(problem.detail.contains("workspace sync"))
        assertEquals(0, notifications)
        assertEquals(2, sync.syncMetadataWithFilesystem().total)
        assertEquals(setOf("one.txt", "two.txt"), sync.listFreshFiles().map { it.relativePath }.toSet())
        assertEquals(1, notifications)
        now += 6_000_000_000L
        assertFailsWith<WorkspaceFileException> { sync.listFreshFiles() }
    }

    @Test
    fun `implicit scan cannot discover a file in the middle of an application mutation`() {
        val store = FakeWorkspaceFileStore()
        val sync = WorkspaceFileSyncOperations(store, { root }, WorkspaceMimeTypeDetector(), { _, _, _, _, _ -> })
        val entered = CountDownLatch(1)
        val finish = CountDownLatch(1)
        Executors.newSingleThreadExecutor().use { worker ->
            val mutation =
                worker.submit {
                    sync.managedMutation {
                        Files.writeString(root.resolve("new.txt"), "fixture")
                        entered.countDown()
                        check(finish.await(5, TimeUnit.SECONDS))
                    }
                }
            try {
                check(entered.await(5, TimeUnit.SECONDS))
                assertFailsWith<WorkspaceFileException> { sync.listFreshFiles() }
                assertTrue(store.listWorkspaceFiles().isEmpty())
            } finally {
                finish.countDown()
            }
            mutation.get(5, TimeUnit.SECONDS)
            assertEquals("new.txt", sync.listFreshFiles().single().relativePath)
        }
    }

    @Test
    fun `filesystem without change time does not reuse an observation`() {
        val store = FakeWorkspaceFileStore()
        val sync = WorkspaceFileSyncOperations(store, { root }, WorkspaceMimeTypeDetector(), { _, _, _, _, _ -> })
        val file = Files.writeString(root.resolve("one.txt"), "one")
        val record = sync.listFreshFiles().single()
        val attributes = Files.readAttributes(file, BasicFileAttributes::class.java)
        val cache = WorkspaceObservationCache()

        cache.remember(record, attributes, null)

        assertFalse(cache.matches(record, attributes, null))
    }
}
