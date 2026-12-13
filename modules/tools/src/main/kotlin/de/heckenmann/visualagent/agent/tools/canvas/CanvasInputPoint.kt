package de.heckenmann.visualagent.agent.tools.canvas

import de.heckenmann.visualagent.agent.tools.api.ToolInputContract
import de.heckenmann.visualagent.agent.tools.api.ToolInputField

@ToolInputContract
internal class CanvasInputPoint(
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
)
