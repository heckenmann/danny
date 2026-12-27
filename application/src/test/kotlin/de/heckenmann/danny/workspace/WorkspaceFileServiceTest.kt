/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.agent.javascript.JavaScriptWorkspaceReadLimitExceededException
import de.heckenmann.danny.protocol.WorkspaceMutation
import de.heckenmann.danny.protocol.WorkspaceMutationFailure
import de.heckenmann.danny.protocol.WorkspaceMutationOutcome
import de.heckenmann.danny.protocol.WorkspaceMutationSource
import de.heckenmann.danny.testsupport.TestPng
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.junit.jupiter.api.Test
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceFileServiceTest {
    @Test
    fun `workspace rejects relative database paths instead of using the working directory`() {
        assertFailsWith<IllegalArgumentException> {
            WorkspaceFileService(FakeWorkspaceFileStore(), "relative/danny.db")
        }
    }

    @Test
    fun `workspace root is derived from database directory`() =
        withDatabasePath("jdbc:h2:file:${tempDir().resolve("db/danny")}") { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)

            assertTrue(service.workspaceRoot().endsWith("db/workspace"))
        }

    @Test
    fun `import stores metadata hash duplicate names rename and delete`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val store = FakeWorkspaceFileStore()
            val service = WorkspaceFileService(store, dbPath)
            val source = tempDir().resolve("notes.txt")
            Files.writeString(source, "Alpha")

            val first = service.importFile(source.toFile())
            val second = service.importFile(source.toFile())
            val renamed = service.renameFile(first.id, "renamed")

            assertEquals("imports/notes.txt", first.relativePath)
            assertEquals("imports/notes-1.txt", second.relativePath)
            assertNotEquals(first.id, second.id)
            assertEquals("imports/renamed.txt", renamed.relativePath)
            assertEquals("Alpha", service.resolveManagedPath(renamed.relativePath).readText())
            assertTrue(service.hash(renamed).matches(Regex("[a-f0-9]{64}")))
            assertTrue(service.deleteFile(renamed.id))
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
            service.createManagedFile("target", "notes.txt", "keep".toByteArray(), "text/plain")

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
                    WorkspaceMutationOutcome.Conflict("target/notes.txt"),
                    WorkspaceMutationOutcome.Applied("target/other.txt"),
                    WorkspaceMutationOutcome.Rejected(WorkspaceMutationFailure.RECURSIVE_CONFIRMATION_REQUIRED),
                    WorkspaceMutationOutcome.Applied(null),
                ),
                results,
            )
            assertEquals(setOf("source/notes.txt", "target/notes.txt"), service.listFiles().map { it.relativePath }.toSet())
            assertEquals("keep", service.workspaceRoot().resolve("target/notes.txt").readText())
        }

    @Test
    fun `javascript workspace reads enforce their byte limit before string materialization`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val writer = WorkspaceJavaScriptWriter(service)
            writer.write("reports/large.txt", "0123456789")

            assertFailsWith<JavaScriptWorkspaceReadLimitExceededException> {
                writer.read("reports/large.txt", 4)
            }
            assertEquals("0123456789", writer.read("reports/large.txt", 10).content)
        }

    @Test
    fun `javascript rejects oversized direct files without computing their digest`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val writer = WorkspaceJavaScriptWriter(service)
            val logicalSize = Int.MAX_VALUE.toLong() + 1
            // Use a sparse file to exercise the size gate without allocating gigabytes.
            RandomAccessFile(service.workspaceRoot().resolve("large.txt").toFile(), "rw").use { it.setLength(logicalSize) }

            assertFailsWith<JavaScriptWorkspaceReadLimitExceededException> { writer.read("large.txt", 1024) }
            val record = service.requireFileWithoutContent(null, "large.txt")
            assertEquals(logicalSize, record.sizeBytes)
            assertNull(record.sha256)
        }

    @Test
    fun `javascript writer rejects symlinked ancestor before creating children`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val writer = WorkspaceJavaScriptWriter(service)
            val outside = tempDir().resolve("outside").also { it.createDirectories() }
            val link = service.workspaceRoot().resolve("linked")
            val linkCreated = runCatching { Files.createSymbolicLink(link, outside) }.isSuccess
            if (!linkCreated) return@withDatabasePath

            assertFailsWith<IllegalArgumentException> {
                writer.write("linked/new/file.txt", "must stay inside")
            }
            assertTrue(!outside.resolve("new").exists())
        }

    @Test
    fun `deleting a managed JavaScript file publishes one activity event`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val events = WorkspaceFileActivityEventBus()
            val messages = mutableListOf<String>()
            val registration = events.addListener { messages += it.message }
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath, activityEvents = events)
            val writer = WorkspaceJavaScriptWriter(service)

            val file = writer.write("reports/result.md", "content")
            writer.delete(file.relativePath)

            assertEquals(2, messages.size, messages.toString())
            assertEquals(1, messages.count { it.startsWith("Workspace file deleted") }, messages.toString())
            registration.close()
        }

    @Test
    fun `delete removes stale metadata when the managed file is already missing`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val store = FakeWorkspaceFileStore()
            val service = WorkspaceFileService(store, dbPath)
            val record = service.createManagedFile("imports", "stale.txt", "gone".toByteArray(), "text/plain")
            service.resolveManagedPath(record.relativePath).deleteIfExists()

            assertTrue(service.deleteFile(record.id))
            assertTrue(service.listFiles().none { it.id == record.id })
        }

    @Test
    fun `byte import targets the requested browser directory`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)

            val imported = service.importFile("projects/demo", "notes.txt", "hello".toByteArray())

            assertEquals("projects/demo/notes.txt", imported.relativePath)
        }

    @Test
    fun `create directory lists an empty workspace folder`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)

            assertEquals("projects/demo", service.createDirectory("projects", "demo"))
            assertEquals(listOf("projects", "projects/demo"), service.listDirectories())
        }

    @Test
    fun `directory deletion requires explicit recursion and removes nested metadata`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val store = FakeWorkspaceFileStore()
            val service = WorkspaceFileService(store, dbPath)
            val nested = service.importFile("projects/demo/nested", "notes.txt", "content".toByteArray())
            val unmanaged = service.workspaceRoot().resolve("projects/demo/nested/unmanaged.bin")
            unmanaged.writeText("unmanaged")

            assertFailsWith<IllegalArgumentException> { service.deleteDirectory("projects/demo") }
            assertTrue(service.resolveManagedPath(nested.relativePath).isRegularFile())

            val deletion = service.deleteDirectory("projects/demo", recursive = true)

            assertEquals(2, deletion.deletedFiles)
            assertEquals(1, deletion.deletedMetadata)
            assertTrue(service.listFiles().none { it.id == nested.id })
            assertTrue(!unmanaged.toFile().exists())
            assertTrue(service.listDirectories().none { it.startsWith("projects/demo") })
        }

    @Test
    fun `directory deletion does not allow deleting the workspace root`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)

            assertFailsWith<IllegalArgumentException> { service.deleteDirectory("", recursive = true) }
        }

    @Test
    fun `pdf text extraction and page preview rendering create generated workspace image`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val pdf = tempDir().resolve("sample.pdf")
            writePdf(pdf, "Hello PDF")
            val imported = service.importFile(pdf.toFile())

            val text = service.extractPdfText(imported)
            val preview = service.renderPdfPage(imported, 1)
            val info = service.imageInfo(preview)

            assertTrue(text.text.contains("Hello PDF"))
            assertEquals("generated/sample-page-1.png", preview.relativePath)
            assertEquals("image/png", preview.mimeType)
            assertEquals(1200, info.width)
            assertEquals(1600, info.height)
            assertTrue(service.resolveManagedPath(preview.relativePath).isRegularFile())
        }

    @Test
    fun `image metadata and base64 are available`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val imagePath = tempDir().resolve("pixel.png")
            TestPng.write(imagePath, 2, 3)
            val imported = service.importFile(imagePath.toFile())

            val info = service.imageInfo(imported)
            val bytes = service.imageBytes(imported)

            assertEquals(2, info.width)
            assertEquals(3, info.height)
            assertEquals("image/png", bytes.mimeType)
            assertTrue(bytes.base64.isNotBlank())
        }

    @Test
    fun `MIME detection uses content instead of extension or stored metadata`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val imported = service.createManagedFile("imports", "notes.png", "plain text".toByteArray(), "image/png")

            val detected = service.detectMimeType(imported)

            assertEquals("text/plain", detected.detectedMimeType)
            assertEquals("image/png", detected.storedMimeType)
            assertEquals(imported.sizeBytes, detected.sizeBytes)
            assertEquals(imported.sha256, detected.sha256)
        }

    @Test
    fun `search matches metadata and text content`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val service = WorkspaceFileService(FakeWorkspaceFileStore(), dbPath)
            val textFile = tempDir().resolve("notes.txt")
            Files.writeString(textFile, "Project Falcon is ready")
            val imported = service.importFile(textFile.toFile())

            val metadata = service.searchFiles(requireNotNull(imported.sha256).take(12))
            val content = service.searchFiles("falcon")

            assertEquals(
                imported.id,
                metadata
                    .matches
                    .single()
                    .record
                    .id,
            )
            assertEquals(
                "metadata",
                metadata
                    .matches
                    .single()
                    .matchType,
            )
            assertEquals(
                imported.id,
                content
                    .matches
                    .single()
                    .record
                    .id,
            )
            assertEquals(
                "content",
                content
                    .matches
                    .single()
                    .matchType,
            )
        }

    @Test
    fun `sync reconciles missing changed and unmanaged workspace files`() =
        withDatabasePath(tempDir().resolve("data/danny.db").toString()) { dbPath ->
            val store = FakeWorkspaceFileStore()
            val service = WorkspaceFileService(store, dbPath)
            val created =
                service.createManagedFile(
                    "canvas",
                    "diagram.draw",
                    "<drawing/>".toByteArray(),
                    "application/vnd.danny.canvas+xml",
                )
            val removed = service.createManagedFile("imports", "removed.txt", "gone".toByteArray(), "text/plain")
            service.resolveManagedPath(created.relativePath).writeText("<drawing>changed</drawing>")
            service.resolveManagedPath(removed.relativePath).deleteIfExists()
            val unmanaged = service.workspaceRoot().resolve("imports/unmanaged.txt")
            unmanaged.parent.createDirectories()
            unmanaged.writeText("new")

            val report = service.syncMetadataWithFilesystem()

            assertEquals(1, report.added)
            assertEquals(1, report.updated)
            assertEquals(1, report.removed)
            assertTrue(service.listFiles().any { it.relativePath == "imports/unmanaged.txt" })
            assertEquals("<drawing>changed</drawing>", service.readText(service.requireFile(created.id, null)))
        }

    private fun withDatabasePath(
        path: String,
        block: (String) -> Unit,
    ) {
        block(path)
    }

    private fun tempDir(): Path = Files.createTempDirectory("danny-workspace-test")

    private fun writePdf(
        path: Path,
        text: String,
    ) {
        path.parent?.createDirectories()
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
                stream.newLineAtOffset(72f, 720f)
                stream.showText(text)
                stream.endText()
            }
            document.save(path.toFile())
        }
    }
}
