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
