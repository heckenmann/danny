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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@de.heckenmann.danny.testsupport.DatabaseTest
class KnowledgeDbWorkspaceFileTest {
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
}
