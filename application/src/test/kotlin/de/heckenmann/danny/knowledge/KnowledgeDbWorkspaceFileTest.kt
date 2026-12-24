/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge

import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@de.heckenmann.danny.testsupport.DatabaseTest
class KnowledgeDbWorkspaceFileTest {
    @Test
    fun `unknown content metadata persists and uses revision guards`() {
        val dbFile = Files.createTempFile("danny-workspace-unknown", ".db")
        KnowledgeDbTestFactory.create(dbFile.toString()).use { db ->
            val unknown = discoveredRecord().copy(sha256 = null, mimeType = "application/octet-stream")
            assertTrue(db.reconcileWorkspaceFile(null, unknown))
            assertEquals(unknown, db.getWorkspaceFile(unknown.id))
            val observed = unknown.copy(sha256 = "b".repeat(64), updatedAt = Instant.EPOCH.plusSeconds(1))
            assertTrue(db.reconcileWorkspaceFile(unknown, observed))
            assertFalse(db.deleteWorkspaceFileIfCurrent(unknown))
            assertTrue(db.reconcileWorkspaceFile(observed, unknown.copy(updatedAt = Instant.EPOCH.plusSeconds(2))))
            assertTrue(db.deleteWorkspaceFileIfCurrent(unknown.copy(updatedAt = Instant.EPOCH.plusSeconds(2))))
        }
    }

    @Test
    fun `workspace file store saves lists finds and deletes metadata`() {
        val dbFile = Files.createTempFile("danny-workspace", ".db")
        KnowledgeDbTestFactory.create(dbFile.toString()).use { db ->
            val record =
                WorkspaceFileRecord(
                    id = "file-1",
                    relativePath = "imports/a.txt",
                    originalName = "a.txt",
                    mimeType = "text/plain",
                    sizeBytes = 5,
                    sha256 = "a".repeat(64),
                    extractedText = "Alpha",
                    importedAt = Instant.EPOCH,
                    updatedAt = Instant.EPOCH,
                )

            db.saveWorkspaceFile(record)

            assertEquals(record, db.getWorkspaceFile("file-1"))
            assertEquals(record, db.getWorkspaceFileByPath("imports/a.txt"))
            assertEquals(listOf(record), db.listWorkspaceFiles())
            assertTrue(db.deleteWorkspaceFile("file-1"))
            assertFalse(db.deleteWorkspaceFile("file-1"))
            assertNotNull(db)
        }
    }

    @Test
    fun `reconciliation cannot overwrite or delete a newer row revision`() {
        val dbFile = Files.createTempFile("danny-workspace-reconcile", ".db")
        KnowledgeDbTestFactory.create(dbFile.toString()).use { db ->
            val first = discoveredRecord()
            assertTrue(db.reconcileWorkspaceFile(null, first))
            assertFalse(db.reconcileWorkspaceFile(null, first.copy(id = "racing-file")))
            val newer = first.copy(sha256 = "b".repeat(64), updatedAt = Instant.EPOCH.plusSeconds(1))
            db.saveWorkspaceFile(newer)
            assertFalse(db.reconcileWorkspaceFile(first, first.copy(sha256 = "c".repeat(64))))
            assertFalse(db.deleteWorkspaceFileIfCurrent(first))
            assertEquals(newer, db.getWorkspaceFile(first.id))
            val changed = newer.copy(sizeBytes = 17, sha256 = "d".repeat(64), updatedAt = Instant.EPOCH.plusSeconds(2))
            assertTrue(db.reconcileWorkspaceFile(newer, changed))
            assertEquals(changed, db.getWorkspaceFile(first.id))
            assertTrue(db.deleteWorkspaceFileIfCurrent(changed))
            assertFalse(db.deleteWorkspaceFileIfCurrent(changed))
        }
    }

    @Test
    fun `concurrent discovery creates exactly one stable record for a relative path`() {
        val dbFile = Files.createTempFile("danny-workspace-concurrency", ".db")
        KnowledgeDbTestFactory.create(dbFile.toString()).use { db ->
            val first = discoveredRecord()
            val second = first.copy(id = "another-discovery")
            val start = CountDownLatch(1)
            Executors.newFixedThreadPool(2).use { pool ->
                val attempts =
                    listOf(first, second).map { record ->
                        pool.submit<Boolean> {
                            check(start.await(5, TimeUnit.SECONDS))
                            db.reconcileWorkspaceFile(null, record)
                        }
                    }
                start.countDown()
                assertEquals(1, attempts.count { it.get(10, TimeUnit.SECONDS) })
                assertTrue(db.getWorkspaceFileByPath(first.relativePath) in listOf(first, second))
                assertEquals(1, db.listWorkspaceFiles().size)
            }
        }
    }

    @Test
    fun `legacy native path separators can be reconciled without losing the file id`() {
        val dbFile = Files.createTempFile("danny-workspace-legacy-path", ".db")
        KnowledgeDbTestFactory.create(dbFile.toString()).use { db ->
            val canonical = discoveredRecord()
            val legacy = canonical.copy(relativePath = "external\\a.txt")
            db.saveWorkspaceFile(legacy)
            assertTrue(db.reconcileWorkspaceFile(legacy, canonical))
            assertEquals(canonical, db.getWorkspaceFile(legacy.id))
            assertEquals(1, db.listWorkspaceFiles().size)
        }
    }

    private fun discoveredRecord() =
        WorkspaceFileRecord(
            id = "discovered-file",
            relativePath = "external/a.txt",
            originalName = "a.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            sha256 = "a".repeat(64),
            extractedText = null,
            importedAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
}
