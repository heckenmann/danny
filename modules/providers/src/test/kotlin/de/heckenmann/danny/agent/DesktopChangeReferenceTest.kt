/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopChangeReferenceTest {
    @Test
    fun `fresh reference precedes the current user turn for main and worker requests only`() {
        val source = DesktopChangeReference { "#2 Canvas.Clear" }
        val original = ChatRequestContext(messages = listOf(Message("user", "next")))
        assertEquals(original, original.withDesktopChanges(source))
        val worker = original.copy(metadata = mapOf("agentId" to "worker"))
        assertEquals(worker, worker.withDesktopChanges(source))
        for (metadata in listOf(mapOf("agent" to "main"), mapOf("agentId" to "worker"))) {
            val current = original.copy(metadata = metadata, enabledTools = setOf(ToolId("canvas"))).withDesktopChanges(source)
            assertTrue(
                current.messages
                    .first()
                    .content
                    .contains("#2 Canvas.Clear"),
            )
            assertEquals(original.messages.single(), current.messages.last())
        }
        assertEquals(1, original.messages.size)
    }
}
