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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasToolSelectionOperationTest {
    @Test
    fun `canvas tool forwards revision checked selection operations`() {
        val port = mockk<CanvasToolPort>()
        var editJson: String? = null
        every { port.applyEdit(any()) } answers {
            editJson = firstArg()
            "{}"
        }

        val result =
            CanvasTool(port).execute(
                """{"action":"applyEdit","edit":{"revision":9,"documentId":"doc","selectionIds":["a","b","c"],"selectionOperation":{"action":"DISTRIBUTE_HORIZONTAL","spacing":24.0}}}""",
            )

        assertTrue(result.success)
        val edit = Json.parseToJsonElement(requireNotNull(editJson)).jsonObject
        assertEquals("9", edit["revision"]!!.jsonPrimitive.content)
        assertEquals(setOf("a", "b", "c"), edit["selectionIds"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        assertEquals("DISTRIBUTE_HORIZONTAL", edit["selectionOperation"]!!.jsonObject["action"]!!.jsonPrimitive.content)
        assertEquals("24.0", edit["selectionOperation"]!!.jsonObject["spacing"]!!.jsonPrimitive.content)
    }
}
