/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.testsupport.TestPng
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class WorkspaceScanPdfToolTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `workspace file tool recommends OCR first for an image-only PDF`() {
        val service = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("data/danny.db").toString())
        val pixel = directory.resolve("pixel.png")
        TestPng.write(pixel, 1, 1)
        val scan = directory.resolve("scan.pdf")
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            val image = PDImageXObject.createFromFileByExtension(pixel.toFile(), document)
            PDPageContentStream(document, page).use { it.drawImage(image, 72f, 600f, 100f, 100f) }
            document.save(scan.toFile())
        }
        val pdf = service.importFile(scan.toFile())
        val tool = workspaceFileTool(service, mockk())
        repeat(2) { attempt ->
            val response = tool.execute("""{"action":"extractPdfText","id":"${pdf.id}"}""")
            val result = Json.parseToJsonElement(response.content).jsonObject
            assertTrue(response.success)
            assertEquals("", result["content"]!!.jsonPrimitive.content)
            assertEquals((attempt == 1).toString(), result["cached"]!!.jsonPrimitive.content)
            val warning = result["warning"]!!.jsonObject
            assertEquals("NO_EXTRACTABLE_PDF_TEXT", warning["code"]!!.jsonPrimitive.content)
            assertTrue(warning["message"]!!.jsonPrimitive.content.contains("run OCR first"))
        }
    }
}
