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
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

class CanvasConnectorToolTest {
    @Test
    fun `canvas tool forwards revision checked connector lifecycle edits`() {
        val port = mockk<CanvasToolPort>()
        every { port.snapshot() } returns """{"revision":9,"documentId":"doc-1","figures":[]}"""
        every { port.applyConnectorEdit(any()) } returns """{"revision":10,"documentId":"doc-1","figures":[]}"""
        val result =
            CanvasTool(port).execute(
                """{"action":"editConnector","connectorEdit":{"action":"CREATE","revision":9,"documentId":"doc-1","start":{"x":10,"y":20},"end":{"x":80,"y":60},"color":"#123456","strokeStyle":"dashed"}}""",
            )

        assertTrue(result.success)
        verify {
            port.applyConnectorEdit(
                match {
                    it.contains("\"action\":\"CREATE\"") &&
                        it.contains("\"revision\":9") &&
                        it.contains("\"strokeStyle\":\"dashed\"")
                },
            )
        }
    }
}
