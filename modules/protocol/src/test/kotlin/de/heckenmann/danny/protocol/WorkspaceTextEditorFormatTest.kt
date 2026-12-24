/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Verifies that desktop and server use the same eligibility hints and specialized document exclusions. */
class WorkspaceTextEditorFormatTest {
    @Test
    fun `known extensions supply hints even for generic metadata`() {
        assertEquals(WorkspaceTextEditorFormat.MARKDOWN, workspaceTextEditorFormat("reports\\notes.MD", "application/octet-stream"))
        assertEquals(WorkspaceTextEditorFormat.JSON, workspaceTextEditorFormat("reports/data.JSON", "application/json"))
        assertEquals(WorkspaceTextEditorFormat.KOTLIN, workspaceTextEditorFormat("source/Test.kt", "application/octet-stream"))
    }

    @Test
    fun `an unrecognized name still opens when the metadata describes text`() {
        assertEquals(WorkspaceTextEditorFormat.PLAIN_TEXT, workspaceTextEditorFormat("README", " Text/Plain; charset=UTF-8"))
    }

    @Test
    fun `specialized workspace documents and unrelated binary types do not get editor hints`() {
        assertNull(workspaceTextEditorFormat("assets/plot.JHD", "text/plain"))
        assertNull(workspaceTextEditorFormat("assets/sketch.draw", "text/plain"))
        assertNull(workspaceTextEditorFormat("assets/diagram.canvas", "text/xml"))
        assertNull(workspaceTextEditorFormat("assets/diagram.xml", "application/vnd.danny.canvas+xml"))
        assertNull(workspaceTextEditorFormat("assets/handbook.pdf", "application/pdf"))
        assertNull(workspaceTextEditorFormat("assets/reports.md/handbook.pdf", "application/pdf"))
    }
}
