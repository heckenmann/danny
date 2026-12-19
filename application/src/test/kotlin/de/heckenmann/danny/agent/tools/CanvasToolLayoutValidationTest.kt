/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasToolLayoutValidationTest {
    @Test
    fun `validate layout forwards revision and scope and returns diagnostics`() {
        val port = mockk<CanvasToolPort>()
        var requestJson: String? = null
        every { port.validateLayout(any()) } answers {
            requestJson = firstArg()
            """{"revision":7,"complete":true,"findings":[]}"""
        }
        val tool = CanvasTool(port)

        val result =
            tool.execute(
                """{"action":"validateLayout","validation":{"expectedRevision":7,"documentId":"doc-1","scope":{"figureIds":["label-1"],"region":{"x":0,"y":0,"width":100,"height":80}},"minimumSpacing":16}}""",
                emptyMap(),
            )

        assertTrue(result.success)
        assertEquals(
            7,
            Json
                .parseToJsonElement(result.content)
                .jsonObject["revision"]!!
                .jsonPrimitive.content
                .toInt(),
        )
        val forwarded = Json.parseToJsonElement(requireNotNull(requestJson)).jsonObject
        assertEquals("7", forwarded["expectedRevision"]!!.jsonPrimitive.content)
        assertEquals(
            "label-1",
            forwarded["scope"]!!
                .jsonObject["figureIds"]!!
                .jsonArray
                .single()
                .jsonPrimitive.content,
        )
        verify(exactly = 1) { port.validateLayout(any()) }
    }
}
