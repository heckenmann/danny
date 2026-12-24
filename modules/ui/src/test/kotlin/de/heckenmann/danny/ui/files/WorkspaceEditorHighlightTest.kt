/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import androidx.compose.ui.graphics.Color
import de.heckenmann.danny.protocol.WorkspaceTextEditorFormat
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ensures lightweight coloring does not change content or exceed the bounded prefix. */
class WorkspaceEditorHighlightTest {
    @Test
    fun `each supported syntax colors tokens but retains the complete content`() {
        val samples =
            mapOf(
                WorkspaceTextEditorFormat.JSON to """{"name":true}""",
                WorkspaceTextEditorFormat.XML to "<tag/>",
                WorkspaceTextEditorFormat.JAVA to "public class Sample {}",
                WorkspaceTextEditorFormat.KOTLIN to "val name = \"Danny\"",
                WorkspaceTextEditorFormat.CSV to "name,value",
                WorkspaceTextEditorFormat.MARKDOWN to "# Heading",
            )
        for ((format, source) in samples) {
            val result = highlightWorkspaceEditorText(source, format, Color.Magenta)
            assertEquals(source, result.text)
            assertTrue(result.spanStyles.isNotEmpty(), "Expected color spans for $format")
        }
    }

    @Test
    fun `a trailing token beyond the budget stays plain without truncating the document`() {
        val text = " ".repeat(40_000) + "null"
        val result = highlightWorkspaceEditorText(text, WorkspaceTextEditorFormat.JSON, Color.Magenta)
        assertEquals(text, result.text)
        assertTrue(result.spanStyles.isEmpty())
    }
}
