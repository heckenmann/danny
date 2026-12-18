/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.canvas.CanvasTool
import de.heckenmann.danny.canvas.withCanvasService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasTextToolTest {
    @Test
    fun `updateText forwards stable identity and current document revision`() {
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns
            """{"revision":7,"documentId":"doc-1","figures":[{"id":"text-1","type":"text"}]}"""
        every { port.applyEdit(any()) } returns """{"revision":8,"documentId":"doc-1","figures":[]}"""

        val result =
            CanvasTool(port).execute(
                """{"action":"updateText","figureId":"text-1","revision":7,"documentId":"doc-1","text":"Hello\nworld"}""",
            )

        assertTrue(result.success)
        verify {
            port.applyEdit(
                match {
                    it.contains("\"figureId\":\"text-1\"") &&
                        it.contains("\"text\":\"Hello\\nworld\"") &&
                        it.contains("\"revision\":7") &&
                        it.contains("\"documentId\":\"doc-1\"")
                },
            )
        }
    }

    @Test
    fun `measureText forwards optional width and font size without reading canvas state`() {
        val port = mockk<CanvasToolPort>()
        every { port.measureText("Résumé 🙂", 96.0, 20.0) } returns """{"lineCount":2,"overflow":false}"""

        val result =
            CanvasTool(port).execute(
                """{"action":"measureText","text":"Résumé 🙂","width":96,"fontSize":20}""",
            )

        assertTrue(result.success)
        verify(exactly = 0) { port.snapshot() }
        verify { port.measureText("Résumé 🙂", 96.0, 20.0) }
    }

    @Test
    fun `measureText leaves the canvas revision and undo history unchanged`() =
        withCanvasService { service, workspace ->
            service.drawText("Unchanged scene", 0.0, 0.0, "#fff")
            val before = service.snapshot()
            val tool = CanvasTool(CanvasToolPortAdapter(service, FakeConversationStore(), workspace))

            val result = tool.execute("""{"action":"measureText","text":"Résumé 🙂","width":96,"fontSize":20}""")

            assertTrue(result.success)
            assertTrue(result.content.contains("baseline"))
            assertTrue(result.content.contains("lineCount"))
            assertEquals(before, service.snapshot())
        }
}
