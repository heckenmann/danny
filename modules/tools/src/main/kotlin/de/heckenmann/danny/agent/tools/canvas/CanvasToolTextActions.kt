/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.success
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal fun CanvasToolPort.drawText(input: kotlinx.serialization.json.JsonObject): ToolResult =
    success(
        CanvasToolConstants.TOOL_ID,
        drawText(
            text = input.requiredString("text"),
            x = input.requiredDouble("x"),
            y = input.requiredDouble("y"),
            color = input.stringValue("color") ?: CanvasToolConstants.DEFAULT_TEXT_COLOR,
        ),
    )

internal fun CanvasToolPort.updateText(input: kotlinx.serialization.json.JsonObject): ToolResult {
    val figureId = input.stringValue("figureId") ?: error("Provide figureId from the current get.")
    val text = input.stringValue("text") ?: error("Provide text.")
    require(text.length <= MAX_TEXT_CHARS) { "Canvas text must be $MAX_TEXT_CHARS characters or fewer." }
    val revision = input["revision"]?.jsonPrimitive?.longOrNull ?: error("Provide revision from get.")
    val documentId = input.stringValue("documentId") ?: error("Provide documentId from the same get as revision.")
    val snapshot = Json.parseToJsonElement(snapshot()).jsonObject
    require(snapshot["revision"]?.jsonPrimitive?.longOrNull == revision && snapshot["documentId"]?.jsonPrimitive?.content == documentId) {
        "Canvas changed. Call get and retry with the current revision, documentId and figureId."
    }
    val figure =
        snapshot["figures"]?.jsonArray.orEmpty().firstOrNull { it.jsonObject["id"]?.jsonPrimitive?.content == figureId }
            ?: error("Figure no longer exists. Call get and retry with current IDs.")
    val edit =
        buildJsonObject {
            put("revision", revision)
            put("documentId", documentId)
            putJsonArray("textChanges") {
                add(
                    buildJsonObject {
                        put("figureId", figureId)
                        put("text", text)
                    },
                )
            }
        }
    require(
        figure.jsonObject["type"]?.jsonPrimitive?.content == "text" ||
            figure.jsonObject["mindMapRole"]?.jsonPrimitive?.content in setOf("node-card", "node-label"),
    ) {
        "Only text figures and mind-map labels can be edited."
    }
    return success(CanvasToolConstants.TOOL_ID, applyEdit(edit.toString()))
}

internal fun CanvasToolPort.measureText(input: kotlinx.serialization.json.JsonObject): ToolResult {
    val text = input.stringValue("text") ?: error("Provide text.")
    val width = input["width"]?.jsonPrimitive?.doubleOrNull
    val fontSize = input["fontSize"]?.jsonPrimitive?.doubleOrNull ?: 16.0
    return success(CanvasToolConstants.TOOL_ID, measureText(text, width, fontSize))
}

private fun kotlinx.serialization.json.JsonObject.stringValue(name: String): String? = this[name]?.jsonPrimitive?.content

private const val MAX_TEXT_CHARS = 32_768
