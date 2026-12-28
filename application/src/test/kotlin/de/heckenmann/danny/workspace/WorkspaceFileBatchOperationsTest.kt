/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.knowledge.WorkspaceFileStore
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationFailure
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.protocol.WorkspaceReplacementRevision
import de.heckenmann.danny.testsupport.KnowledgeDbTestFactory
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceFileBatchOperationsTest {
    @Test
    fun `move replacement restores both files when the metadata transaction aborts`() {
        KnowledgeDbTestFactory.create("jdbc:h2:mem:workspace-move-replacement-rollback").use { persistence ->
            val backing = persistence.workspaceFileStore
            val store =
                object : WorkspaceFileStore by backing {
                    override fun replaceWorkspaceFileByMove(
                        source: WorkspaceFileRecord,
                        destination: WorkspaceFileRecord,
                        moved: WorkspaceFileRecord,
                    ) {
                        backing.replaceWorkspaceFileByMove(source.copy(updatedAt = source.updatedAt.minusSeconds(1)), destination, moved)
                    }
                }
            val service = WorkspaceFileService(store, tempDir())
            val batch = WorkspaceBatchMutations(service)
            val source = service.createManagedFile("source", "notes.txt", "incoming".toByteArray(), "text/plain")
            val target = service.createManagedFile("target", "notes.txt", "before".toByteArray(), "text/plain")
            val original = WorkspaceMutation.Transfer(WorkspaceMutationSource.File(source.id), "target", move = true)
            val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(original)).single())
            val retry = original.copy(expectedDestination = assertNotNull(conflict.replacement))

            assertEquals(WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.OPERATION_FAILED), batch.apply(listOf(retry)).single())
            assertEquals("incoming", service.resolveManagedPath(source.relativePath).readText())
            assertEquals("before", service.resolveManagedPath(target.relativePath).readText())
            assertEquals(source.relativePath, backing.getWorkspaceFile(source.id)?.relativePath)
            assertEquals(target.relativePath, backing.getWorkspaceFile(target.id)?.relativePath)
        }
    }

    @Test
    fun `move replacement preserves the source identity and removes the destination record`() {
        KnowledgeDbTestFactory.create("jdbc:h2:mem:workspace-move-replacement").use { persistence ->
            val store = persistence.workspaceFileStore
            val service = WorkspaceFileService(store, tempDir())
            val batch = WorkspaceBatchMutations(service)
            val source = service.createManagedFile("source", "notes.txt", "incoming".toByteArray(), "text/plain")
            val target = service.createManagedFile("target", "notes.txt", "before".toByteArray(), "text/plain")
            val original = WorkspaceMutation.Transfer(WorkspaceMutationSource.File(source.id), "target", move = true)
            val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(original)).single())
            val retry = original.copy(expectedDestination = assertNotNull(conflict.replacement))

            assertEquals(WorkspaceMutationOutcome.Applied("target/notes.txt"), batch.apply(listOf(retry)).single())
            assertEquals("incoming", service.resolveManagedPath(target.relativePath).readText())
            assertTrue(!service.workspaceRoot().resolve(source.relativePath).exists())
            assertEquals(target.relativePath, store.getWorkspaceFile(source.id)?.relativePath)
            assertNull(store.getWorkspaceFile(target.id))
        }
    }

    @Test
    fun `copy replacement rejects a changed destination and accepts its fresh revision`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val batch = WorkspaceBatchMutations(service)
            val source = service.createManagedFile("source", "notes.txt", "incoming".toByteArray(), "text/plain")
            val target = service.createManagedFile("target", "notes.txt", "before".toByteArray(), "text/plain")
            val original = WorkspaceMutation.Transfer(WorkspaceMutationSource.File(source.id), "target", move = false)
            val conflict = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(original)).single())
            val oldRevision = assertNotNull(conflict.replacement)
            val path = service.resolveManagedPath(target.relativePath)
            Files.writeString(path, "updated")

            assertIs<WorkspaceMutationOutcome.Conflict>(
                batch.apply(listOf(original.copy(expectedDestination = oldRevision))).single(),
            )
            assertEquals("updated", path.readText())
            service.syncMetadataWithFilesystem()
            val refreshed = assertIs<WorkspaceMutationOutcome.Conflict>(batch.apply(listOf(original)).single())
            val retry = original.copy(expectedDestination = assertNotNull(refreshed.replacement))

            assertEquals(WorkspaceMutationOutcome.Applied("target/notes.txt"), batch.apply(listOf(retry)).single())
            assertEquals("incoming", path.readText())
            assertEquals("incoming", service.resolveManagedPath(source.relativePath).readText())
            assertEquals(setOf(source.id, target.id), service.listFiles().map { it.id }.toSet())
        }

    @Test
    fun `copy and move retain managed workspace metadata`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            service.createManagedFile("reports", "source.md", "content".toByteArray(), "text/markdown")

            val copied = service.copyFile("reports/source.md", "archive/copied.md")
            val moved = service.moveFile("reports/source.md", "published/moved.md")

            assertEquals("archive/copied.md", copied.relativePath)
            assertEquals("published/moved.md", moved.relativePath)
            assertEquals("content", service.resolveManagedPath(copied.relativePath).readText())
            assertEquals("content", service.resolveManagedPath(moved.relativePath).readText())
            assertTrue(!service.workspaceRoot().resolve("reports/source.md").exists())
            assertEquals(setOf("archive/copied.md", "published/moved.md"), service.listFiles().map { it.relativePath }.toSet())
        }

    @Test
    fun `selected file transfer follows the record after rename and never overwrites`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val selected = service.createManagedFile("source", "notes.txt", "selected".toByteArray(), "text/plain")
            service.renameFile(selected.id, "renamed.txt")
            service.createManagedFile("source", "notes.txt", "replacement".toByteArray(), "text/plain")
            service.createManagedFile("destination", "renamed.txt", "keep".toByteArray(), "text/plain")

            assertFailsWith<IllegalArgumentException> { service.transferSelectedFile(selected.id, "destination", move = true) }
            assertEquals("keep", service.workspaceRoot().resolve("destination/renamed.txt").readText())
            assertFailsWith<IllegalArgumentException> {
                service.transferSelectedFile(selected.id, "destination", move = false, requestedName = "../escape.txt")
            }
            val moved = service.transferSelectedFile(selected.id, "destination", move = true, requestedName = "chosen.txt")

            assertEquals(selected.id, moved.id)
            assertEquals("selected", service.workspaceRoot().resolve(moved.relativePath).readText())
            assertEquals("replacement", service.workspaceRoot().resolve("source/notes.txt").readText())
            assertTrue(!service.workspaceRoot().resolve("source/renamed.txt").exists())
        }

    @Test
    fun `workspace mutations report independent results without overwriting existing files`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val batch = WorkspaceBatchMutations(service)
            val colliding = service.createManagedFile("source", "notes.txt", "selected".toByteArray(), "text/plain")
            val other = service.createManagedFile("source", "other.txt", "move".toByteArray(), "text/plain")
            val target = service.createManagedFile("target", "notes.txt", "keep".toByteArray(), "text/plain")

            val results =
                batch.apply(
                    listOf(
                        WorkspaceMutation.Transfer(WorkspaceMutationSource.File(colliding.id), "target", move = true),
                        WorkspaceMutation.Transfer(WorkspaceMutationSource.File(other.id), "target", move = true),
                        WorkspaceMutation.Delete(WorkspaceMutationSource.Directory("source")),
                        WorkspaceMutation.Delete(WorkspaceMutationSource.File(other.id)),
                    ),
                )

            assertEquals(
                listOf(
                    WorkspaceMutationOutcome.Conflict(
                        "target/notes.txt",
                        WorkspaceReplacementRevision(target.id, target.updatedAt.toString(), requireNotNull(target.sha256)),
                    ),
                    WorkspaceMutationOutcome.Applied("target/other.txt"),
                    WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.RECURSIVE_CONFIRMATION_REQUIRED),
                    WorkspaceMutationOutcome.Applied(null),
                ),
                results,
            )
            assertEquals(setOf("source/notes.txt", "target/notes.txt"), service.listFiles().map { it.relativePath }.toSet())
            assertEquals("keep", service.workspaceRoot().resolve("target/notes.txt").readText())
        }

    private fun withDatabasePath(
        path: String,
        block: (String) -> Unit,
    ) {
        block(path)
    }

    private fun tempDir(): Path = Files.createTempDirectory("danny-workspace-test")
}
