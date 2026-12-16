package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.success
import kotlinx.serialization.json.JsonObject

internal fun CanvasToolPort.applyConnectorEdit(input: JsonObject): ToolResult =
    success(
        CanvasToolConstants.TOOL_ID,
        this.applyConnectorEdit(requireNotNull(input["connectorEdit"]) { "Provide connectorEdit." }.toString()),
    )
