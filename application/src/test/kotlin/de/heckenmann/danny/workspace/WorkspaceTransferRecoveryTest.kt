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
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises changes made by independent writers while workspace metadata is being committed. */
class WorkspaceTransferRecoveryTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `move with replacement keeps edits through an open source handle`() {
        checkLateWrite(false)
    }

    @Test
    fun `move with replacement retains recovery data when another writer reuses the source path`() {
        checkLateWrite(true)
    }

    private fun checkLateWrite(reuseName: Boolean) {
        val backing = FakeWorkspaceFileStore()
        lateinit var onCommit: () -> Unit
        val store =
            object : WorkspaceFileStore by backing {
                override fun replaceWorkspaceFileByMove(
                    source: WorkspaceFileRecord,
                    destination: WorkspaceFileRecord,
                    moved: WorkspaceFileRecord,
                ) {
                    onCommit()
                    backing.deleteWorkspaceFile(destination.id)
                    backing.saveWorkspaceFile(moved)
                }
            }
        val files = WorkspaceFileService(store, root)
        val source = files.createManagedFile("source", "notes.txt", "incoming".toByteArray(), "text/plain")
        files.createManagedFile("target", "notes.txt", "before".toByteArray(), "text/plain")
        val path = files.workspaceRoot().resolve(source.relativePath)
        val batch = WorkspaceBatchMutations(files)
        val move = WorkspaceMutation.Transfer(WorkspaceMutationSource.File(source.id), "target", move = true)
        val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(move)).single())
        Files.newOutputStream(path, APPEND).use { writer ->
            // The open handle follows the displaced source even when the path is reused.
            onCommit = {
                if (reuseName) Files.writeString(path, "new owner", CREATE_NEW)
                writer.write("-later".toByteArray())
                writer.flush()
            }
            val retry = move.copy(expectedDestination = assertNotNull(conflict.replacement))
            assertEquals(WorkspaceMutationOutcome.Applied("target/notes.txt"), batch.apply(listOf(retry)).single())
        }
        assertEquals("incoming", Files.readString(files.workspaceRoot().resolve("target/notes.txt")))
        assertEquals(source.id, backing.getWorkspaceFileByPath("target/notes.txt")?.id)
        if (reuseName) {
            assertEquals("new owner", Files.readString(path))
            WorkspaceStagingLease.recoverAbandoned(path.parent) { error("Cleanup failed") }
            val recovery = Files.walk(path.parent).use { paths -> paths.filter { it.fileName.toString() == "original" }.toList().single() }
            assertEquals("incoming-later", Files.readString(recovery))
        } else {
            assertEquals("incoming-later", Files.readString(path))
        }
    }

    @Test
    fun `paste into the source parent allows keep both but never self replacement`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, root)
        val source = files.createManagedFile("source", "notes.txt", "original".toByteArray(), "text/plain")
        val batch = WorkspaceBatchMutations(files)
        for (move in listOf(false, true)) {
            val request = WorkspaceMutation.Transfer(WorkspaceMutationSource.Directory("source"), "", move = move)
            val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(request)).single())
            assertNull(conflict.directoryReplacement)
            val revision = WorkspaceDirectoryReplacementRevisionReader.read(files.workspaceRoot(), files.workspaceRoot().resolve("source"))
            val retry = request.copy(expectedDirectoryDestination = revision)
            assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(retry)).single())
            assertEquals(source, store.getWorkspaceFileByPath("source/notes.txt"))
        }
        assertEquals("copy", files.copySelectedDirectory("source", "", "copy"))
        assertEquals("original", Files.readString(files.workspaceRoot().resolve("copy/notes.txt")))
    }

    @Test
    fun `copy cannot replace an ancestor of its source`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root)
        val nested = Files.createDirectories(files.workspaceRoot().resolve("reports/reports"))
        Files.writeString(nested.resolve("inside.txt"), "keep")
        val request = WorkspaceMutation.Transfer(WorkspaceMutationSource.Directory("reports/reports"), "", move = false)
        val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(WorkspaceBatchMutations(files).apply(listOf(request)).single())
        assertNull(conflict.directoryReplacement)
    }

    @Test
    fun `failed folder registration leaves unrelated replacement at the destination`() {
        checkRollback(replace = false)
    }

    @Test
    fun `failed folder replacement restores the old destination and retains later edits for recovery`() {
        checkRollback(replace = true)
    }

    private fun checkRollback(replace: Boolean) {
        val backing = FakeWorkspaceFileStore()
        lateinit var target: Path
        val store =
            object : WorkspaceFileStore by backing {
                override fun insertWorkspaceFiles(records: List<WorkspaceFileRecord>) {
                    // Model an editor that atomically replaces the published file with a different one.
                    val other = Files.writeString(root.resolve("external"), "other")
                    Files.move(other, target, REPLACE_EXISTING)
                    error("Metadata write failed")
                }

                override fun replaceWorkspaceDirectoryFiles(
                    displaced: List<WorkspaceFileRecord>,
                    relocations: List<Pair<WorkspaceFileRecord, WorkspaceFileRecord>>,
                    insertions: List<WorkspaceFileRecord>,
                ) {
                    // An in-place edit can have the same size as the staged file.
                    Files.writeString(target, "other")
                    error("Metadata write failed")
                }
            }
        val files = WorkspaceFileService(store, root)
        val source = files.createManagedFile("source", "notes.txt", "hello".toByteArray(), "text/plain")
        target = files.workspaceRoot().resolve("target/notes.txt")
        if (replace) files.createManagedFile("target", "notes.txt", "before".toByteArray(), "text/plain")
        val batch = WorkspaceBatchMutations(files)
        val copy = WorkspaceMutation.Transfer(WorkspaceMutationSource.Directory("source"), "", move = false, requestedName = "target")
        val attempt =
            if (replace) {
                val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(copy)).single())
                copy.copy(expectedDirectoryDestination = assertNotNull(conflict.directoryReplacement))
            } else {
                copy
            }
        assertIs<WorkspaceMutationOutcome.Rejected>(batch.apply(listOf(attempt)).single())
        assertEquals("hello", Files.readString(files.workspaceRoot().resolve(source.relativePath)))
        assertEquals(if (replace) "before" else "other", Files.readString(target))
        if (replace) {
            val retained =
                Files.walk(root).use { paths ->
                    paths.anyMatch { it.fileName.toString() == "notes.txt" && Files.readString(it) == "other" }
                }
            assertTrue(retained, "The changed copy must remain recoverable after rollback")
        }
    }
}
