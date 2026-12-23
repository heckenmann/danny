/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class WorkspacePdfTextResultTest {
    @Test
    fun `empty and whitespace-only text recommend OCR first without claiming the document is empty`() {
        for (text in listOf("", " \n")) {
            val result = buildJsonObject { putWorkspacePdfText(text) }
            assertEquals(text, result.getValue("content").jsonPrimitive.content)
            val warning = result.getValue("warning").jsonObject
            assertEquals("NO_EXTRACTABLE_PDF_TEXT", warning.getValue("code").jsonPrimitive.content)
            val message = warning.getValue("message").jsonPrimitive.content
            assertTrue(message.contains("run OCR first"))
            assertTrue(message.contains("does not mean the PDF is empty"))
        }
    }

    @Test
    fun `existing document text is returned unchanged without a warning`() {
        val result = buildJsonObject { putWorkspacePdfText("Existing text") }
        assertEquals("Existing text", result.getValue("content").jsonPrimitive.content)
        assertNull(result["warning"])
    }
}
