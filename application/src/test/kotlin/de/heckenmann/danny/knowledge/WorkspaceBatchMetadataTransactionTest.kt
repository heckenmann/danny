/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.knowledge

import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Exercises all-or-nothing directory metadata changes against the real H2 schema and R2DBC transaction manager. */
class WorkspaceBatchMetadataTransactionTest {
    @Test
    fun `a later occupied path rolls back an earlier copy insert`() {
        KnowledgeDbTestFactory.create("jdbc:h2:mem:workspace-copy-transaction").use { persistence ->
            val store = persistence.workspaceFileStore
            val existing = record("existing", "target/occupied.txt")
            val available = record("copy-one", "target/available.txt")
            val occupied = record("copy-two", existing.relativePath)
            store.saveWorkspaceFile(existing)

            // The first insert succeeds in the transaction, but the second path is already occupied.
            assertFailsWith<IllegalStateException> { store.insertWorkspaceFiles(listOf(available, occupied)) }

            assertEquals(existing, store.getWorkspaceFileByPath(existing.relativePath))
            assertNull(store.getWorkspaceFile(available.id))

            store.insertWorkspaceFiles(listOf(available, occupied.copy(relativePath = "target/second.txt")))
            assertEquals(available, store.getWorkspaceFile(available.id))
            assertEquals("target/second.txt", store.getWorkspaceFile(occupied.id)?.relativePath)
        }
    }

    @Test
    fun `a stale later revision rolls back an earlier move update`() {
        KnowledgeDbTestFactory.create("jdbc:h2:mem:workspace-move-transaction").use { persistence ->
            val store = persistence.workspaceFileStore
            val first = record("first", "source/first.txt")
            val second = record("second", "source/second.txt")
            val firstMoved = first.copy(relativePath = "target/first.txt", updatedAt = first.updatedAt.plusSeconds(1))
            val secondMoved = second.copy(relativePath = "target/second.txt", updatedAt = second.updatedAt.plusSeconds(1))
            store.insertWorkspaceFiles(listOf(first, second))
            val staleSecond = second.copy(updatedAt = second.updatedAt.minusSeconds(1))

            // A stale revision must abort the unit rather than leave one file at the new directory path.
            assertFailsWith<IllegalStateException> {
                store.relocateWorkspaceFiles(listOf(first to firstMoved, staleSecond to secondMoved))
            }

            assertEquals(first, store.getWorkspaceFile(first.id))
            assertEquals(second, store.getWorkspaceFile(second.id))
            assertNull(store.getWorkspaceFileByPath(firstMoved.relativePath))

            store.relocateWorkspaceFiles(listOf(first to firstMoved, second to secondMoved))
            assertEquals(firstMoved, store.getWorkspaceFile(first.id))
            assertEquals(secondMoved, store.getWorkspaceFile(second.id))
        }
    }

    private fun record(
        id: String,
        relativePath: String,
    ): WorkspaceFileRecord =
        WorkspaceFileRecord(
            id = id,
            relativePath = relativePath,
            originalName = relativePath.substringAfterLast('/'),
            mimeType = "text/plain",
            sizeBytes = 1,
            sha256 = "a".repeat(64),
            extractedText = null,
            importedAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
}
