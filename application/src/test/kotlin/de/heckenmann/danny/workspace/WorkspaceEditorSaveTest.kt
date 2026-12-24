/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.TextFileWriteIntent
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers guarded replacement against the real workspace metadata store and the filesystem. */
class WorkspaceEditorSaveTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `save updates bytes and metadata without creating a different file record`() {
        val databasePath = directory.resolve("danny.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { db ->
            val service = WorkspaceFileService(db.workspaceFileStore, databasePath)
            val original = service.importFile("", "note.md", "# Old".encodeToByteArray())
            val before = service.readForEditor(original.id, 128)
            val saved = service.saveEditorText(original.id, "# New 🙂", 128, TextFileWriteIntent.Replace(checkNotNull(before.revision)))
            assertEquals(original.id, saved.id)
            assertEquals(original.originalName, saved.originalName)
            assertEquals(original.mimeType, saved.mimeType)
            assertEquals(original.importedAt, saved.importedAt)
            assertEquals(saved, db.workspaceFileStore.getWorkspaceFile(original.id))
            assertEquals(saved.sha256, service.readForEditor(original.id, 128).revision)
            assertEquals("# New 🙂", Files.readString(service.workspaceRoot().resolve(original.relativePath)))

            val stale =
                assertFailsWith<IllegalArgumentException> {
                    service.saveEditorText(original.id, "stale", 128, TextFileWriteIntent.Replace(checkNotNull(before.revision)))
                }
            assertTrue(stale.message.orEmpty().startsWith("WRITE_CONFLICT"))
            assertEquals("# New 🙂", Files.readString(service.workspaceRoot().resolve(original.relativePath)))
        }
    }

    @Test
    fun `metadata update can claim an unchecked revision only once`() {
        val databasePath = directory.resolve("danny.db").toString()
        KnowledgeDbTestFactory.create(databasePath).use { db ->
            val service = WorkspaceFileService(db.workspaceFileStore, databasePath)
            val original = service.importFile("", "note.txt", "original".encodeToByteArray())
            val unchecked = original.copy(sha256 = null)
            db.workspaceFileStore.saveWorkspaceFile(unchecked)
            // Discovery can leave the digest unknown. A concurrent digest change must still invalidate the old row.
            assertTrue(db.workspaceFileStore.updateWorkspaceFileContent(unchecked, original))
            assertFalse(db.workspaceFileStore.updateWorkspaceFileContent(unchecked, original))
            assertEquals(original, db.workspaceFileStore.getWorkspaceFile(original.id))
        }
    }

    @Test
    fun `failed conditional metadata update restores the original file`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("danny.db").toString())
        val original = service.importFile("", "note.txt", "original".encodeToByteArray())
        val revision = TextFileWriteIntent.Replace(checkNotNull(service.readForEditor(original.id, 128).revision))
        val failure =
            assertFailsWith<IllegalArgumentException> {
                service.saveEditorText(original.id, "replacement", 128, revision)
            }
        assertTrue(failure.message.orEmpty().contains("workspace record changed"))
        assertEquals("original", Files.readString(service.workspaceRoot().resolve(original.relativePath)))
        assertEquals(original, service.requireFile(original.id, null))
    }
}
