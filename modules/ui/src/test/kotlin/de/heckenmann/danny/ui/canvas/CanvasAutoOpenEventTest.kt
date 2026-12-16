package de.heckenmann.visualagent.ui.canvas

import de.heckenmann.visualagent.protocol.ToolActivity
import de.heckenmann.visualagent.protocol.ToolActivityPhase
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
