/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace.pdf

import de.heckenmann.danny.agent.tools.WorkspaceFileTool
import de.heckenmann.danny.agent.tools.WorkspaceFileToolPortAdapter
import de.heckenmann.danny.agent.tools.api.ToolPdfAttachment
import de.heckenmann.danny.agent.tools.api.ToolPdfAttachmentListing
import de.heckenmann.danny.agent.tools.api.ToolWorkspaceFile
import de.heckenmann.danny.agent.tools.api.WorkspaceFileToolPort
import de.heckenmann.danny.error.WorkspaceFileException
import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.WorkspaceFileService
import de.heckenmann.danny.workspace.pdf.PdfAttachmentCatalogFixture.createPdf
import de.heckenmann.danny.workspace.pdf.PdfAttachmentCatalogFixture.file
import de.heckenmann.danny.workspace.pdf.PdfAttachmentCatalogFixture.launchWorker
import io.mockk.mockk
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers managed-attachment parsing using synthesized PDFs with ordinary short text files. */
class PdfAttachmentCatalogTest {
    @Test
    fun `lists two entries and reads only the selected attachment`() {
        val plain = "First attachment\n".encodeToByteArray()
        val compressed = "Second attachment\n".encodeToByteArray()
        val pdf =
            createPdf { document ->
                sortedMapOf(
                    "first.txt" to file(document, "first.txt", plain),
                    "second.txt" to file(document, "second.txt", compressed, COSName.FLATE_DECODE),
                )
            }
        Loader.loadPDF(pdf).use { document ->
            val catalog = PdfAttachmentCatalog.open(document)
            assertEquals(listOf("first.txt", "second.txt"), catalog.list().map { it.displayName })
            assertTrue(catalog.list().all { it.canRead })
            assertContentEquals(compressed, catalog.read(1))
            assertContentEquals(plain, catalog.read(0))
            assertFailsWith<IOException> { catalog.read(2) }
        }
    }

    @Test
    fun `returns no entries when no embedded file catalog exists`() {
        PDDocument().use { document ->
            assertTrue(PdfAttachmentCatalog.open(document).list().isEmpty())
        }
    }

    @Test
    fun `includes page attachments and deduplicates entries also present in the name tree`() {
        val note = "A page attachment".encodeToByteArray()
        val pdf =
            createPdf { document ->
                val named = file(document, "named.txt", "In the name tree".encodeToByteArray())
                val annotated = file(document, "note.txt", note)
                document.getPage(0).annotations.add(PDAnnotationFileAttachment().apply { file = named })
                document.getPage(0).annotations.add(PDAnnotationFileAttachment().apply { file = annotated })
                mapOf("named.txt" to named)
            }
        Loader.loadPDF(pdf).use { document ->
            val catalog = PdfAttachmentCatalog.open(document)
            assertEquals(listOf("named.txt", "note.txt"), catalog.list().map { it.displayName })
            assertContentEquals(note, catalog.read(1))
        }
    }

    @Test
    fun `attachment worker separates metadata and selected bytes`() {
        // Exceed a process pipe buffer so this also exercises concurrent reply draining.
        val payload = "Ordinary fixture text\n".repeat(12_000).encodeToByteArray()
        val pdf = createPdf { document -> mapOf("note.txt" to file(document, "note.txt", payload)) }
        val snapshot = Files.createTempFile("danny-attachment-worker-", ".pdf")
        try {
            Files.write(snapshot, pdf)
            val process = PdfAttachmentProcess(PdfAttachmentCatalogFixture::launchWorker)
            assertEquals(listOf(PdfAttachmentInfo(0, "note.txt", true)), process.list(snapshot))
            assertContentEquals(payload, process.read(snapshot, 0))
            assertFailsWith<IOException> { process.read(snapshot, 1) }
        } finally {
            Files.delete(snapshot)
        }
    }

    @Test
    fun `managed extraction rejects a different file or changed revision before launching`(
        @TempDir staging: Path,
    ) {
        val payload = "Original attachment".encodeToByteArray()
        val original = createPdf { document -> mapOf("note.txt" to file(document, "note.txt", payload)) }
        val revisions = mutableMapOf("first" to original, "other" to original)
        var launches = 0
        val process =
            PdfAttachmentProcess({ path ->
                launches++
                launchWorker(path)
            })
        val access = ManagedPdfAttachmentAccess({ fileId -> fixtureRead(revisions.getValue(fileId)) }, staging, process)

        val listed = access.list("first")
        assertEquals(listOf(PdfAttachmentInfo(0, "note.txt", true)), listed.entries)
        val selected = ManagedPdfAttachmentSelection(listed.fileId, listed.revision, listed.entries.single().selectionIndex)
        assertContentEquals(payload, access.read("first", selected))
        assertFailsWith<IOException> { access.read("other", selected) }

        revisions["first"] = createPdf { document -> mapOf("new.txt" to file(document, "new.txt", byteArrayOf(1))) }
        assertFailsWith<IOException> { access.read("first", selected) }
        assertEquals(2, launches, "Only the valid list and read should reach the parser")
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `workspace attachment access resolves only managed file IDs`(
        @TempDir root: Path,
    ) {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root.resolve("data/agent.db").toString())
        val staging = Files.createDirectory(root.resolve("staging"))
        val payload = "An authorized workspace attachment".encodeToByteArray()
        val document = createPdf { pdf -> mapOf("note.txt" to file(pdf, "note.txt", payload)) }
        val record = files.createManagedFile("imports", "fixture.pdf", document, "application/pdf")
        var launches = 0
        val process =
            PdfAttachmentProcess({ path ->
                launches++
                launchWorker(path)
            })
        val access = files.pdfAttachmentAccess(staging, process)

        val listed = access.list(record.id)
        assertEquals(listOf(PdfAttachmentInfo(0, "note.txt", true)), listed.entries)
        assertContentEquals(payload, access.read(record.id, ManagedPdfAttachmentSelection(record.id, listed.revision, 0)))

        val unmanaged = Files.write(root.resolve("unmanaged.pdf"), document)
        assertFailsWith<WorkspaceFileException> { access.list(unmanaged.toString()) }
        assertEquals(2, launches, "An unmanaged path must not reach the worker")
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `attachment tool lists metadata and imports only an explicit valid selection`(
        @TempDir root: Path,
    ) {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root.resolve("data/agent.db").toString())
        val staging = Files.createDirectory(root.resolve("staging"))
        val payload = "An authorized opaque attachment".encodeToByteArray()
        val document = createPdf { pdf -> mapOf("note.txt" to file(pdf, "note.txt", payload)) }
        val record = files.createManagedFile("imports", "fixture.pdf", document, "application/pdf")
        val process = PdfAttachmentProcess(PdfAttachmentCatalogFixture::launchWorker)
        val access = files.pdfAttachmentAccess(staging, process)
        val importer = WorkspacePdfAttachmentImport(files, staging, process)
        val adapter = WorkspaceFileToolPortAdapter(files, mockk())
        val port =
            object : WorkspaceFileToolPort by adapter {
                override fun listPdfAttachments(file: ToolWorkspaceFile): ToolPdfAttachmentListing {
                    val listing = access.list(file.id)
                    return ToolPdfAttachmentListing(
                        listing.revision,
                        listing.entries.map { ToolPdfAttachment(it.selectionIndex, it.displayName, it.canRead) },
                    )
                }

                override fun importPdfAttachment(
                    file: ToolWorkspaceFile,
                    revision: String,
                    index: Int,
                ): ToolWorkspaceFile {
                    val imported = importer.importSelected(file.id, ManagedPdfAttachmentSelection(file.id, revision, index))
                    return adapter.requireFile(imported.id, null)
                }
            }
        val tool = WorkspaceFileTool(port)
        val listed = tool.execute("""{"action":"listPdfAttachments","id":"${record.id}"}""", emptyMap())
        assertTrue(listed.success, listed.content)
        assertTrue(listed.content.contains("note.txt"))
        assertFalse(listed.content.contains(payload.decodeToString()))
        assertEquals(1, files.listFiles().size)

        val importRequest = """{"action":"importPdfAttachment","id":"${record.id}","attachmentIndex":0"""
        assertFalse(tool.execute("$importRequest}", emptyMap()).success)
        assertEquals(1, files.listFiles().size)

        val revision = access.list(record.id).revision
        val imported = tool.execute("""$importRequest,"attachmentRevision":"$revision"}""", emptyMap())
        assertTrue(imported.success, imported.content)
        assertContentEquals(payload, files.readBytes(files.listFiles().single { it.id != record.id }, 1024))
    }

    @Test
    fun `selected PDF payload is imported without trusting its name or replacing existing files`(
        @TempDir root: Path,
    ) {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), root.resolve("data/agent.db").toString())
        val staging = Files.createDirectory(root.resolve("staging"))
        val payload = "An opaque PDF payload".encodeToByteArray()
        val document = createPdf { pdf -> mapOf("note" to file(pdf, "../../unexpected.command", payload)) }
        val record = files.createManagedFile("imports", "fixture.pdf", document, "application/pdf")
        val existing = files.createManagedFile("imports", "pdf-attachment-1.bin", byteArrayOf(42))
        val process = PdfAttachmentProcess(PdfAttachmentCatalogFixture::launchWorker)
        val listed = files.pdfAttachmentAccess(staging, process).list(record.id)
        val selection = ManagedPdfAttachmentSelection(record.id, listed.revision, 0)
        val importer = WorkspacePdfAttachmentImport(files, staging, process)

        val rejected = selection.copy(revision = "stale")
        assertFailsWith<IOException> { importer.importSelected(record.id, rejected) }
        assertEquals(2, files.listFiles().size)

        val imported = importer.importSelected(record.id, selection)
        assertTrue(imported.relativePath.matches(Regex("imports/pdf-attachment-1-[0-9]+[.]bin")))
        assertContentEquals(payload, files.readBytes(imported, 1024))
        assertContentEquals(byteArrayOf(42), files.readBytes(existing, 1024))
        assertEquals(3, files.listFiles().size)
        assertEquals(0L, Files.list(staging).use { it.count() })
    }

    @Test
    fun `packaged parser works with only its dedicated runtime jars`(
        @TempDir root: Path,
    ) {
        val runtime = Path.of(checkNotNull(System.getProperty("danny.test.pdfAttachmentRuntime")))
        val jars = Files.list(runtime).use { paths -> paths.sorted().toList() }
        assertTrue(jars.isNotEmpty())
        assertTrue(jars.all { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jar") })
        assertTrue(jars.none { it.fileName.toString().startsWith("spring-") })
        val snapshot = root.resolve("snapshot.pdf")
        val payload = "Packaged parser fixture".encodeToByteArray()
        Files.write(snapshot, createPdf { pdf -> mapOf("note.txt" to file(pdf, "note.txt", payload)) })

        // Validate the artifact classpath here, independently of host support for Linux namespaces.
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val process =
            PdfAttachmentProcess({ path ->
                ProcessBuilder(
                    java,
                    "-Xmx96m",
                    "-cp",
                    jars.joinToString(File.pathSeparator),
                    PdfAttachmentWorker::class.java.name,
                    path.toString(),
                ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            })
        assertEquals(listOf(PdfAttachmentInfo(0, "note.txt", true)), process.list(snapshot))
        assertContentEquals(payload, process.read(snapshot, 0))
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DANNY_TEST_PDF_ATTACHMENT_SANDBOX", matches = "true")
    fun `packaged parser lists and extracts inside the real Linux sandbox`(
        @TempDir root: Path,
    ) {
        // Opt in only on a Linux host provisioned for bubblewrap; setup errors fail this smoke.
        val runtime = Path.of(checkNotNull(System.getProperty("danny.test.pdfAttachmentRuntime")))
        val jars = Files.list(runtime).use { paths -> paths.sorted().toList() }
        val javaHome = Path.of(System.getProperty("java.home"))
        val process = PdfAttachmentProcess(LinuxPdfAttachmentSandbox(javaHome, jars)::launch)
        val snapshot = root.resolve("snapshot.pdf")
        val payload = "Linux sandbox fixture".encodeToByteArray()
        Files.write(snapshot, createPdf { pdf -> mapOf("note.txt" to file(pdf, "note.txt", payload)) })

        assertEquals(listOf(PdfAttachmentInfo(0, "note.txt", true)), process.list(snapshot))
        assertContentEquals(payload, process.read(snapshot, 0))
        assertFailsWith<IOException> { process.read(snapshot, 1) }
    }

    private fun fixtureRead(contents: ByteArray): FileContentRead =
        object : FileContentRead {
            override val sizeBytes = contents.size.toLong()

            override fun readRange(
                offset: Long,
                maximumBytes: Int,
            ): ByteArray = contents.copyOfRange(offset.toInt(), minOf(contents.size, offset.toInt() + maximumBytes))

            override fun close() = Unit
        }

    @Test
    fun `rejects invalid child frames before returning any payload`() {
        // A declared length larger than the payload must not allocate or return partial data.
        assertFailsWith<IOException> {
            PdfAttachmentFrames.decodeBody(frame { writeInt(Int.MAX_VALUE) })
        }
        assertFailsWith<IOException> {
            PdfAttachmentFrames.decodeBody(
                frame {
                    writeInt(2)
                    writeByte(1)
                },
            )
        }
        assertFailsWith<IOException> {
            PdfAttachmentFrames.decodeList(frame { writeShort(PdfAttachmentFrames.MAX_ENTRIES + 1) })
        }
        assertFailsWith<IOException> {
            PdfAttachmentFrames.decodeList(
                frame {
                    writeShort(0)
                    writeByte(1)
                },
            )
        }
    }

    private fun frame(body: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream()
            .also { bytes ->
                DataOutputStream(bytes).use { output ->
                    output.writeInt(PdfAttachmentFrames.VERSION)
                    output.body()
                }
            }.toByteArray()
}
