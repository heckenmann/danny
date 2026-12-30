/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WorkspaceDirectoryMovesTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `moving a normalized recursive selection keeps every nested ID and no flat siblings`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root)
        val nested = Files.createDirectories(files.workspaceRoot().resolve("reports/nested"))
        val originals =
            List(101) { index ->
                Files.writeString(nested.resolve("$index.txt"), "content-$index")
                files.requireFileWithoutContent(null, "reports/nested/$index.txt")
            }
        files.createDirectory("", "archive")
        val transfer = WorkspaceMutation.Transfer(WorkspaceMutationSource.Directory("reports"), "archive", move = true)
        val outcomes = WorkspaceBatchMutations(files).apply(listOf(transfer))
        assertEquals(listOf(WorkspaceMutationOutcome.Applied("archive/reports")), outcomes)
        val archive = files.workspaceRoot().resolve("archive")
        assertEquals(listOf("reports"), Files.list(archive).use { it.map { path -> path.fileName.toString() }.toList() })
        assertFalse(Files.exists(files.workspaceRoot().resolve("reports")))
        for ((index, record) in originals.withIndex()) {
            assertEquals("archive/reports/nested/$index.txt", store.getWorkspaceFile(record.id)?.relativePath)
            assertEquals("content-$index", Files.readString(archive.resolve("reports/nested/$index.txt")))
        }
    }

    @Test
    fun `move preserves nested records and empty directories without clobbering`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root)
        val nested = Files.createDirectories(files.workspaceRoot().resolve("source/nested"))
        Files.writeString(nested.resolve("notes.txt"), "notes")
        val note = files.requireFileWithoutContent(null, "source/nested/notes.txt")
        files.createDirectory("source", "empty")
        files.createDirectory("", "target")
        files.createDirectory("target", "source")

        val problem = assertFailsWith<WorkspaceDestinationConflict> { files.moveSelectedDirectory("source", "target", null) }
        assertEquals("target/source", problem.relativePath)
        assertFailsWith<IllegalArgumentException> { files.moveSelectedDirectory("source", "source/nested", null) }
        assertEquals("target/moved", files.moveSelectedDirectory("source", "target", "moved"))

        assertEquals("target/moved/nested/notes.txt", store.getWorkspaceFile(note.id)?.relativePath)
        assertTrue(Files.isDirectory(files.workspaceRoot().resolve("target/moved/empty")))
        assertFalse(Files.exists(files.workspaceRoot().resolve("source")))
    }

    @Test
    fun `metadata failure restores the original folder and its files`() {
        val backing = FakeWorkspaceFileStore()
        val store =
            object : WorkspaceFileStore by backing {
                override fun relocateWorkspaceFiles(relocations: List<Pair<WorkspaceFileRecord, WorkspaceFileRecord>>) {
                    error("simulated metadata failure")
                }
            }
        val files = WorkspaceFileService(store, root)
        val before = files.createManagedFile("source", "notes.txt", "notes".toByteArray(), "text/plain")
        files.createDirectory("", "target")

        assertFailsWith<IllegalStateException> { files.moveSelectedDirectory("source", "target", null) }

        assertEquals(before, store.getWorkspaceFile(before.id))
        assertEquals("notes", Files.readString(files.workspaceRoot().resolve("source/notes.txt")))
        assertFalse(Files.exists(files.workspaceRoot().resolve("target/source")))
    }

    @Test
    fun `directory copy preserves bytes and empty folders but gives each copied file a new id`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root)
        val original = files.createManagedFile("source", "notes.txt", "notes".toByteArray(), "text/plain")
        files.createDirectory("source", "empty")
        files.createDirectory("", "target")

        assertEquals("target/copy", files.copySelectedDirectory("source", "target", "copy"))

        val copied = checkNotNull(store.getWorkspaceFileByPath("target/copy/notes.txt"))
        assertNotEquals(original.id, copied.id)
        assertEquals("notes", Files.readString(files.workspaceRoot().resolve(copied.relativePath)))
        assertTrue(Files.isDirectory(files.workspaceRoot().resolve("target/copy/empty")))
        assertEquals(original, store.getWorkspaceFile(original.id))
        assertFalse(Files.list(root).use { paths -> paths.anyMatch { it.fileName.toString().startsWith(".danny-folder-copy-") } })
    }

    @Test
    fun `failed metadata publication removes the copied folder without changing the source`() {
        val backing = FakeWorkspaceFileStore()
        val store =
            object : WorkspaceFileStore by backing {
                override fun insertWorkspaceFiles(records: List<WorkspaceFileRecord>) {
                    error("simulated metadata failure")
                }
            }
        val files = WorkspaceFileService(store, root)
        val original = files.createManagedFile("source", "notes.txt", "notes".toByteArray(), "text/plain")
        files.createDirectory("", "target")

        assertFailsWith<IllegalStateException> { files.copySelectedDirectory("source", "target", null) }

        assertEquals(listOf(original), backing.listWorkspaceFiles())
        assertEquals("notes", Files.readString(files.workspaceRoot().resolve(original.relativePath)))
        assertFalse(Files.exists(files.workspaceRoot().resolve("target/source")))
        assertFalse(Files.list(root).use { paths -> paths.anyMatch { it.fileName.toString().startsWith(".danny-folder-copy-") } })
    }
}
