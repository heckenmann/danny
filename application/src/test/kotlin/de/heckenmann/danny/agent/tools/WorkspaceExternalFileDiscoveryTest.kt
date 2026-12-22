/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.workspace.WorkspaceFileActivityEventBus
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.mockk
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises discovery and reconciliation through the actual model-facing workspace tool. */
class WorkspaceExternalFileDiscoveryTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `a newly extracted nested file can be read by path before explicit sync`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val relative = "checkout/docs/readme.txt"
        val file = files.workspaceRoot().resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, "external test fixture")
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        assertNull(store.getWorkspaceFileByPath(relative))
        val read = tool.execute("""{"action":"readText","path":"$relative"}""")
        assertTrue(read.success)
        assertTrue(read.content.contains("external test fixture"))
        val id = files.requireFile(null, relative).id
        assertTrue(tool.execute("""{"action":"list"}""").content.contains(relative))
        assertEquals(0, files.syncMetadataWithFilesystem().added)
        assertEquals(id, files.requireFile(null, relative).id)
    }

    @Test
    fun `untracked links and paths outside the workspace are not discovered`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val outside = Files.writeString(temp.resolve("outside.txt"), "not workspace content")
        val link = files.workspaceRoot().resolve("outside-link.txt")
        assumeTrue(runCatching { Files.createSymbolicLink(link, outside) }.isSuccess)
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        val read = tool.execute("""{"action":"readText","path":"outside-link.txt"}""")
        assertFalse(read.success)
        assertFalse(read.content.contains("not workspace content"))
        assertNull(store.getWorkspaceFileByPath("outside-link.txt"))
        assertFalse(tool.execute("""{"action":"readText","path":"../outside.txt"}""").success)
    }

    @Test
    fun `reconciliation preserves id and invalidates extracted text on content replacement`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val original = files.writeText("folder/sample.txt", "old content")
        store.saveWorkspaceFile(original.copy(extractedText = "old cache"))
        Files.writeString(files.resolveManagedPath(original.relativePath), "different content")

        assertEquals(1, files.syncMetadataWithFilesystem().updated)
        val refreshed = files.requireFile(null, original.relativePath)
        assertEquals(original.id, refreshed.id)
        assertNull(refreshed.extractedText)
        assertEquals("different content", files.readText(refreshed))
        assertEquals(0, files.syncMetadataWithFilesystem().updated)
    }

    @Test
    fun `same size external edits with restored modification time invalidate cached metadata`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val original = files.writeText("folder/sample.txt", "old")
        store.saveWorkspaceFile(original.copy(extractedText = "old cache"))
        val path = files.resolveManagedPath(original.relativePath)
        val modified = Files.getLastModifiedTime(path)

        Files.writeString(path, "new")
        Files.setLastModifiedTime(path, modified)

        val refreshed = files.requireFile(null, original.relativePath)
        assertEquals(original.id, refreshed.id)
        assertFalse(original.sha256 == refreshed.sha256)
        assertNull(refreshed.extractedText)
    }

    @Test
    fun `precomputed download metadata is rechecked after registration`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val original = files.writeText("folder/sample.txt", "old")
        val path = files.resolveManagedPath(original.relativePath)
        val modified = Files.getLastModifiedTime(path)
        Files.writeString(path, "new")
        Files.setLastModifiedTime(path, modified)

        files.recordManagedFile(path, "sample.txt", sizeBytes = 3, sha256 = original.sha256)

        val refreshed = files.requireFile(null, original.relativePath)
        assertEquals(original.id, refreshed.id)
        assertFalse(original.sha256 == refreshed.sha256)
    }

    @Test
    fun `private skill revision files remain outside automatic discovery and sync`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val relative = "skills/.revisions/example/reference.txt"
        val privateFile = files.workspaceRoot().resolve(relative)
        Files.createDirectories(privateFile.parent)
        Files.writeString(privateFile, "private fixture")
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        assertFalse(tool.execute("""{"action":"readText","path":"$relative"}""").success)
        assertEquals(0, files.syncMetadataWithFilesystem().added)
        assertNull(store.getWorkspaceFileByPath(relative))
    }

    @Test
    fun `list search and glob discover preexisting files and reflect replacement rename and deletion`() {
        val store = FakeWorkspaceFileStore()
        val db = temp.resolve("data/danny.db").toString()
        val firstService = WorkspaceFileService(store, db)
        val path = firstService.workspaceRoot().resolve("checkout/nested/old.txt")
        Files.createDirectories(path.parent)
        Files.writeString(path, "initial needle")
        val files = WorkspaceFileService(store, db)
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        assertTrue(tool.execute("""{"action":"list"}""").content.contains("checkout/nested/old.txt"))
        val originalId = files.requireFile(null, "checkout/nested/old.txt").id
        Files.writeString(path, "replacement search term")
        assertTrue(tool.execute("""{"action":"search","query":"replacement"}""").content.contains("checkout/nested/old.txt"))
        assertEquals(originalId, files.requireFile(null, "checkout/nested/old.txt").id)

        val renamed = Files.move(path, path.resolveSibling("new.txt"))
        val glob = tool.execute("""{"action":"glob","path":"checkout","pattern":"**"}""")
        assertTrue(glob.success)
        assertTrue(glob.content.contains("checkout/nested/new.txt"))
        assertFalse(glob.content.contains("checkout/nested/old.txt"))
        Files.delete(renamed)
        assertFalse(tool.execute("""{"action":"readText","path":"checkout/nested/new.txt"}""").success)
        assertFalse(tool.execute("""{"action":"list"}""").content.contains("checkout/nested/new.txt"))
    }

    @Test
    fun `pending download parts are never promoted to managed files`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val partial = Files.createTempFile(files.workspaceRoot(), ".danny-download-", ".part")
        Files.writeString(partial, "unfinished test download")
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        assertFalse(tool.execute("""{"action":"list"}""").content.contains(partial.fileName.toString()))
        assertFalse(tool.execute("""{"action":"readText","path":"${partial.fileName}"}""").success)
        assertEquals(0, files.syncMetadataWithFilesystem().added)
        assertTrue(store.listWorkspaceFiles().isEmpty())
    }

    @Test
    fun `a replaced ancestor link is removed from listings without inspecting the target`() {
        val store = FakeWorkspaceFileStore()
        val files = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val record = files.writeText("folder/previous.txt", "managed fixture")
        val outside = Files.createDirectory(temp.resolve("external"))
        Files.writeString(outside.resolve("previous.txt"), "external fixture")
        val folder = files.workspaceRoot().resolve("folder")
        Files.delete(folder.resolve("previous.txt"))
        Files.delete(folder)
        assumeTrue(runCatching { Files.createSymbolicLink(folder, outside) }.isSuccess)
        val tool = WorkspaceFileTool(WorkspaceFileToolPortAdapter(files, mockk()))

        assertFalse(tool.execute("""{"action":"readText","path":"folder/previous.txt"}""").success)
        val list = tool.execute("""{"action":"list"}""")
        assertTrue(list.success)
        assertFalse(list.content.contains(record.relativePath))
        assertNull(store.getWorkspaceFile(record.id))
        assertEquals("external fixture", Files.readString(outside.resolve("previous.txt")))
    }

    @Test
    fun `implicit reconciliation preserves a legacy id and publishes no activity event`() {
        val store = FakeWorkspaceFileStore()
        val db = temp.resolve("data/danny.db").toString()
        val original = WorkspaceFileService(store, db).writeText("folder/existing.txt", "fixture")
        store.saveWorkspaceFile(original.copy(relativePath = "folder\\existing.txt"))
        val events = WorkspaceFileActivityEventBus()
        val observed = mutableListOf<String>()
        events.addListener { observed += it.message }.use {
            val files = WorkspaceFileService(store, db, activityEvents = events)
            assertEquals(original.id, files.requireFile(null, "folder/existing.txt").id)
            assertEquals("folder/existing.txt", files.listFiles().single().relativePath)
            assertTrue(observed.isEmpty())
        }
    }
}
