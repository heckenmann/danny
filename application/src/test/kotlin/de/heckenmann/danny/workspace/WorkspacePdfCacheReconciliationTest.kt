/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Text extraction is not allowed to publish stale metadata. */
class WorkspacePdfCacheReconciliationTest {
    @TempDir
    lateinit var temp: Path

    @Test
    fun `a small PDF remains readable by ID when a bounded listing has no content budget`() {
        val store = FakeWorkspaceFileStore()
        val service = WorkspaceFileService(store, temp)
        val root = service.workspaceRoot()
        java.nio.file.Files
            .createDirectories(root)
        java.nio.file.Files
            .writeString(root.resolve("notes.txt"), "Other workspace content")
        writePdf(root.resolve("valid.pdf"), "Visible")
        java.nio.file.Files
            .writeString(root.resolve("wrong.pdf"), "This is not a PDF")
        val limited =
            WorkspaceFileSyncOperations(
                store,
                { root },
                WorkspaceMimeTypeDetector(),
                { _, _, _, _, _ -> },
                automaticBudget = { WorkspaceReconciliationBudget(bytesRemaining = 1) },
            )
        val entries = limited.listFreshFiles().associateBy { it.relativePath }
        assertEquals(3, entries.size)
        assertTrue(entries.values.all { it.sha256 == null && it.mimeType == "application/octet-stream" })

        fun read(path: String) =
            service.rangeSource(entries.getValue(path).id).openFileRead().use { it.readCompleteBytes(32L * 1024 * 1024) }
        // Exercise the same managed ranges before any manual sync; no tile renderer or UI is required.
        org.apache.pdfbox.Loader
            .loadPDF(read("valid.pdf"))
            .use { assertEquals(1, it.numberOfPages) }
        kotlin.test.assertFailsWith<java.io.IOException> {
            org.apache.pdfbox.Loader
                .loadPDF(read("wrong.pdf"))
                .close()
        }
        assertTrue(store.listWorkspaceFiles().all { it.sha256 == null })
        limited.syncMetadataWithFilesystem()
        val refreshed = limited.listFreshFiles().associateBy { it.relativePath }
        assertEquals("application/pdf", refreshed.getValue("valid.pdf").mimeType)
        assertFalse(refreshed.getValue("wrong.pdf").mimeType == "application/pdf")
    }

    @Test
    fun `pdf text without a verified content revision is not cached`() {
        val store = FakeWorkspaceFileStore()
        val service = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val pdf = temp.resolve("sample.pdf")
        writePdf(pdf, "Current PDF")
        val unknown = service.importFile(pdf.toFile()).copy(sha256 = null, extractedText = "Outdated text")
        store.saveWorkspaceFile(unknown)

        val result = service.extractPdfText(unknown)
        assertFalse(result.cached)
        assertTrue(result.text.contains("Current PDF"))
        assertEquals(unknown, store.getWorkspaceFile(unknown.id))
    }

    @Test
    fun `pdf extraction from an old metadata revision cannot replace a newer row`() {
        val store = FakeWorkspaceFileStore()
        val service = WorkspaceFileService(store, temp.resolve("data/danny.db").toString())
        val pdf = temp.resolve("sample.pdf")
        writePdf(pdf, "PDF snapshot")
        val stale = service.importFile(pdf.toFile())
        val newer = stale.copy(updatedAt = stale.updatedAt.plusSeconds(1), sha256 = "b".repeat(64))
        store.saveWorkspaceFile(newer)

        assertTrue(service.extractPdfText(stale).text.contains("PDF snapshot"))
        assertEquals(newer, store.getWorkspaceFile(stale.id))
    }

    private fun writePdf(
        path: Path,
        text: String,
    ) {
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
