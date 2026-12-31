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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A bounded implicit list cannot pretend to reconcile a bigger tree. */
class WorkspaceReconciliationBudgetTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `a direct path lookup cannot mix a new name into a recent complete listing`() {
        val sync =
            WorkspaceFileSyncOperations(
                FakeWorkspaceFileStore(),
                { root },
                WorkspaceMimeTypeDetector(),
                { _, _, _, _, _ -> },
                automaticBudget = { WorkspaceReconciliationBudget(entriesRemaining = 1) },
                nanoTime = { 0L },
            )
        val old = setOf("one.txt", "two.txt")
        val renamed = setOf("three.txt", "four.txt")
        old.forEach { Files.writeString(root.resolve(it), it) }
        assertEquals(2, sync.syncMetadataWithFilesystem().total)
        // Reading a known, unchanged file must not discard the complete snapshot.
        assertEquals("one.txt", sync.resolveFile(null, "one.txt")?.relativePath)
        assertEquals(old, sync.listFreshFiles().map { it.relativePath }.toSet())
        old.zip(renamed).forEach { (from, to) -> Files.move(root.resolve(from), root.resolve(to)) }
        assertEquals("three.txt", sync.resolveFileForRange("three.txt")?.relativePath)
        // The range lookup registers one new file, but neither old name has been reconciled.
        val failure = assertFailsWith<WorkspaceFileException> { sync.listFreshFiles() }
        assertTrue(failure.detail.contains("workspace sync"))
        assertEquals(2, sync.syncMetadataWithFilesystem().total)
        assertEquals(renamed, sync.listFreshFiles().map { it.relativePath }.toSet())
    }

    @Test
    fun `existing oversized file remains listable after restarting the service`() {
        val store = FakeWorkspaceFileStore()
        val file = Files.writeString(root.resolve("large.txt"), "file exceeds the automatic hash budget")
        val first = WorkspaceFileSyncOperations(store, { root }, WorkspaceMimeTypeDetector(), { _, _, _, _, _ -> })
        val original = diagnosePlatformFailure { first.listFreshFiles().single() }
        val modified = Files.getLastModifiedTime(file)
        Files.writeString(file, "FILE EXCEEDS THE AUTOMATIC HASH BUDGET")
        Files.setLastModifiedTime(file, modified)
        val restarted =
            WorkspaceFileSyncOperations(
                store,
                { root },
                WorkspaceMimeTypeDetector(),
                { _, _, _, _, _ -> },
                automaticBudget = { WorkspaceReconciliationBudget(bytesRemaining = 1) },
            )

        val listed = diagnosePlatformFailure { restarted.listFreshFiles().single() }
        assertEquals(original.id, listed.id)
        assertEquals("large.txt", listed.relativePath)
        assertEquals(Files.size(file), listed.sizeBytes)
        assertNull(listed.sha256)
        assertNull(listed.extractedText)
        assertEquals("application/octet-stream", listed.mimeType)
        assertEquals(listed, store.getWorkspaceFile(listed.id))
        assertEquals(1, restarted.syncMetadataWithFilesystem().total)
        assertEquals(WorkspaceFilePaths.sha256(file), store.getWorkspaceFile(listed.id)?.sha256)
    }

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

        val problem = assertFailsWith<WorkspaceFileException> { diagnosePlatformFailure { sync.listFreshFiles() } }
        assertTrue(problem.detail.contains("workspace sync"))
        assertEquals(0, notifications)
        assertEquals(2, diagnosePlatformFailure { sync.syncMetadataWithFilesystem().total })
        assertEquals(setOf("one.txt", "two.txt"), diagnosePlatformFailure { sync.listFreshFiles().map { it.relativePath }.toSet() })
        assertEquals(1, notifications)
        Files.move(root.resolve("one.txt"), root.resolve("three.txt"))
        Files.move(root.resolve("two.txt"), root.resolve("four.txt"))
        assertEquals(setOf("one.txt", "two.txt"), sync.listFreshFiles().map { it.relativePath }.toSet())
        now += 6_000_000_000L
        assertFailsWith<WorkspaceFileException> { sync.listFreshFiles() }
        sync.syncMetadataWithFilesystem()
        assertEquals(setOf("three.txt", "four.txt"), sync.listFreshFiles().map { it.relativePath }.toSet())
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
                assertFailsWith<WorkspaceFileException> { diagnosePlatformFailure { sync.listFreshFiles() } }
                assertTrue(store.listWorkspaceFiles().isEmpty())
            } finally {
                finish.countDown()
            }
            mutation.get(5, TimeUnit.SECONDS)
            assertEquals("new.txt", diagnosePlatformFailure { sync.listFreshFiles().single().relativePath })
        }
    }

    @Test
    fun `filesystem without change time does not reuse an observation`() {
        val store = FakeWorkspaceFileStore()
        val sync = WorkspaceFileSyncOperations(store, { root }, WorkspaceMimeTypeDetector(), { _, _, _, _, _ -> })
        val file = Files.writeString(root.resolve("one.txt"), "one")
        val record = diagnosePlatformFailure { sync.listFreshFiles().single() }
        val attributes = Files.readAttributes(file, BasicFileAttributes::class.java)
        val cache = WorkspaceObservationCache()

        cache.remember(record, attributes, null)

        assertFalse(cache.matches(record, attributes, null))
    }

    private fun <T> diagnosePlatformFailure(operation: () -> T): T =
        try {
            operation()
        } catch (failure: IllegalArgumentException) {
            throw AssertionError(failure.stackTraceToString(), failure)
        }
}
