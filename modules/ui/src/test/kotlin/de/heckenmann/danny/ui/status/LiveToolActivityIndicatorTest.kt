/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.status

import de.heckenmann.danny.protocol.ToolActivity
import de.heckenmann.danny.protocol.ToolActivityPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveToolActivityIndicatorTest {
    @Test
    fun `last agent change survives read activity without lighting the busy indicator`() {
        val holder = InFlightStateHolder()
        val change = ToolActivity("canvas", phase = ToolActivityPhase.FINISHED, changedArea = "Canvas")
        holder.onToolEvent(change)
        holder.onToolEvent(change.copy(changedArea = null))
        holder.onToolEvent(change.copy(success = false, changedArea = "Files"))
        assertEquals("Canvas", holder.state.value.lastAgentChange)
        assertEquals(0, holder.state.value.totalActive)
    }

    @Test
    fun `finishing one concurrent invocation keeps the other invocation active`() {
        val holder = InFlightStateHolder()
        val first = ToolActivity("terminal", "request", ToolActivityPhase.STARTED, executionId = "first")
        val second = first.copy(executionId = "second")
        holder.onToolEvent(first)
        holder.onToolEvent(second)
        holder.onToolEvent(first.copy(phase = ToolActivityPhase.UPDATED))
        holder.onToolEvent(first.copy(phase = ToolActivityPhase.FINISHED))
        assertEquals(setOf("terminal"), holder.state.value.pendingToolIds)
        holder.onToolEvent(second.copy(phase = ToolActivityPhase.FINISHED))
        assertTrue(
            holder.state.value.pendingToolIds
                .isEmpty(),
        )
    }
}
