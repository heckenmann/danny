/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.InterruptedIOException
import java.nio.file.Path

internal class BoundedPdfTextTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `whole document output stops at the requested prefix`() {
        openExample().use {
            assertEquals("Alpha", it.readTextPrefix(5))
            assertEquals("Alpha first page\nBeta second page", it.readTextPrefix(200).replace("\r\n", "\n"))
        }
    }

    @Test
    fun `page extraction starts on the selected page and keeps its output bound`() {
        openExample().use {
            assertEquals("Beta", it.readTextPrefix(4, page = 2))
            assertEquals("Beta second page", it.readTextPrefix(200, page = 2))
            assertThrows(IllegalArgumentException::class.java) { it.readTextPrefix(200, page = 3) }
        }
    }

    @Test
    fun `interruption is not treated as successful truncation`() {
        openExample().use {
            try {
                Thread.currentThread().interrupt()
                assertThrows(InterruptedIOException::class.java) { it.readTextPrefix(200) }
            } finally {
                Thread.interrupted()
            }
        }
    }

    private fun openExample(): PDDocument {
        val file = root.resolve("example.pdf").toFile()
        PDDocument().use { document ->
            for (text in listOf("Alpha first page", "Beta second page")) {
                val page = PDPage()
                document.addPage(page)
                PDPageContentStream(document, page).use { output ->
                    output.beginText()
                    output.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
                    output.newLineAtOffset(30f, 740f)
                    output.showText(text)
                    output.endText()
                }
            }
            document.save(file)
        }
        return Loader.loadPDF(file)
    }
}
