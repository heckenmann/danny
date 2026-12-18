/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.canvas

import de.heckenmann.danny.protocol.ToolActivity
import de.heckenmann.danny.protocol.ToolActivityPhase
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasAutoOpenEventTest {
    @Test
    fun `only successful visible canvas mutations request opening`() {
        val committedCanvasEdit = ToolActivity("canvas", phase = ToolActivityPhase.FINISHED, changedArea = "Canvas")

        assertTrue(committedCanvasEdit.shouldAutoOpenCanvas())
        assertFalse(committedCanvasEdit.copy(phase = ToolActivityPhase.STARTED).shouldAutoOpenCanvas())
        assertFalse(committedCanvasEdit.copy(success = false).shouldAutoOpenCanvas())
        assertFalse(committedCanvasEdit.copy(changedArea = null).shouldAutoOpenCanvas())
        assertFalse(committedCanvasEdit.copy(changedArea = "Files").shouldAutoOpenCanvas())
        assertFalse(committedCanvasEdit.copy(toolId = "workspace:file").shouldAutoOpenCanvas())
    }
}
