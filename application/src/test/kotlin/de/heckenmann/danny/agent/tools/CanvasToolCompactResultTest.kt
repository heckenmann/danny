/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasToolCompactResultTest {
    @Test
    fun `get accepts a selective query while legacy get remains a full snapshot`() {
        val tool = newCanvasTool()

        val result = tool.execute("""{"action":"get","query":{"detail":"summary","limit":5}}""")
        val content = Json.parseToJsonElement(result.content).jsonObject

        assertTrue(result.success)
        assertTrue(content["documentId"]!!.jsonPrimitive.content.isNotBlank())
        assertTrue(content["query"]!!.jsonObject.containsKey("returned"))
        assertTrue(content["figures"]!!.jsonArray.isEmpty())
    }

    @Test
    fun `mutations can opt into a compact changed ID result`() {
        val canvas = FakeCanvasOperations()
        val tool = newCanvasTool(canvas)

        val result = tool.execute("""{"action":"drawText","text":"Hello","x":10,"y":20,"resultMode":"compact"}""")
        val content = Json.parseToJsonElement(result.content).jsonObject

        assertTrue(result.success)
        assertEquals(
            canvas.lastFigure.id,
            content["changedIds"]!!
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        assertTrue(content["removedIds"]!!.jsonArray.isEmpty())
        assertTrue(content["affectedBounds"]!!.jsonObject.containsKey("x"))
        assertTrue(content["revision"] != null)
        assertTrue(content["figures"] == null)
        val createdId = canvas.lastFigure.id

        val removed = tool.execute("""{"action":"clear","resultMode":"compact"}""")
        val removedContent = Json.parseToJsonElement(removed.content).jsonObject

        assertEquals(
            createdId,
            removedContent["removedIds"]!!
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
    }

    private fun newCanvasTool(canvas: FakeCanvasOperations = FakeCanvasOperations()) =
        CanvasTool(
            CanvasToolPortAdapter(
                canvas,
                FakeConversationStore(),
                mockk<WorkspaceFileService>(relaxed = true),
            ),
        )
}
