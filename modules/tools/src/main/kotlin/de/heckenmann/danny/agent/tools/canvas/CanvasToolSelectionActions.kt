/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.CanvasToolPort
import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.string
import de.heckenmann.danny.agent.tools.success
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal fun CanvasToolPort.layers(): ToolResult {
    val snapshot = Json.parseToJsonElement(snapshot()).jsonObject
    val figures = snapshot["figures"]?.jsonArray.orEmpty()
    val layers =
        figures.asReversed().map { element ->
            val figure = element.jsonObject
            val content = figure["content"]?.jsonPrimitive?.content
            buildJsonObject {
                put("id", figure["id"]?.jsonPrimitive?.content.orEmpty())
                put("index", figure["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1)
                val type = figure["type"]?.jsonPrimitive?.content.orEmpty()
                val role = figure["mindMapRole"]?.jsonPrimitive?.content
                figure["displayName"]?.jsonPrimitive?.content?.let { put("displayName", it) }
                put("type", type)
                figure["mindMapId"]?.let { put("mindMapId", it) }
                figure["mindMapNodeId"]?.let { put("mindMapNodeId", it) }
                figure["groupId"]?.let { put("groupId", it) }
                role?.let { put("role", it) }
                put("supportsColor", type != "image" && role != "connector")
                put("supportsOutline", type in SHAPE_TYPES && role != "connector")
                if (!content.isNullOrBlank()) put("name", content)
            }
        }
    val result =
        buildJsonObject {
            snapshot["revision"]?.let { put("revision", it) }
            snapshot["documentId"]?.let { put("documentId", it) }
            put("layers", buildJsonArray { layers.forEach(::add) })
        }
    return success(CanvasToolConstants.TOOL_ID, result.toString())
}

internal fun CanvasToolPort.setStyle(input: JsonObject): ToolResult {
    val color = input["color"]?.jsonPrimitive?.content
    val strokeColor = input["strokeColor"]?.jsonPrimitive?.content
    val clearStroke = input["clearStroke"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true
    require(color != null || strokeColor != null || clearStroke) { "Provide color, strokeColor or clearStroke." }
    val snapshot = Json.parseToJsonElement(snapshot()).jsonObject
    val revision = input["revision"]?.jsonPrimitive?.longOrNull ?: error("Provide the revision returned by get.")
    val documentId = input["documentId"]?.jsonPrimitive?.content ?: error("Provide the documentId returned by get.")
    require(snapshot["revision"]?.jsonPrimitive?.longOrNull == revision && snapshot["documentId"]?.jsonPrimitive?.content == documentId) {
        "Canvas changed. Call get and retry with the current revision, documentId and figure IDs."
    }
    val figures = snapshot["figures"]?.jsonArray.orEmpty().associateBy { it.jsonObject["id"]?.jsonPrimitive?.content }
    val ids = selectionIds(input)
    require(ids.isNotEmpty()) { "Provide one or more selectionIds returned by get." }
    require(ids.all(figures::containsKey)) { "A selected figure no longer exists. Call get and retry with current figure IDs." }
    val skippedIds = mutableListOf<String>()
    val changes =
        buildJsonArray {
            ids.forEach { id ->
                val figure = requireNotNull(figures[id]).jsonObject
                val type = figure["type"]?.jsonPrimitive?.content.orEmpty()
                val role = figure["mindMapRole"]?.jsonPrimitive?.content
                val supportsColor = color != null && type != "image" && role != "connector"
                val supportsStroke = (strokeColor != null || clearStroke) && type in SHAPE_TYPES && role != "connector"
                if (!supportsColor && !supportsStroke) {
                    skippedIds += id
                    return@forEach
                }
                add(
                    buildJsonObject {
                        put("figureId", id)
                        if (supportsColor) put("color", requireNotNull(color))
                        if (supportsStroke) {
                            strokeColor?.let { put("strokeColor", it) }
                            put("updateStrokeColor", true)
                        }
                    },
                )
            }
        }
    require(changes.isNotEmpty()) { "None of the selected figures supports the requested color change." }
    val updatedIds = changes.map { it.jsonObject["figureId"]!!.jsonPrimitive.content }
    val result = applyEdit(selectionEdit(input).with("styleChanges", changes).toString())
    return success(
        CanvasToolConstants.TOOL_ID,
        buildJsonObject {
            put("snapshot", Json.parseToJsonElement(result))
            put("updatedIds", buildJsonArray { updatedIds.forEach { add(JsonPrimitive(it)) } })
            put("skippedIds", buildJsonArray { skippedIds.forEach { add(JsonPrimitive(it)) } })
        }.toString(),
    )
}

internal fun CanvasToolPort.stack(
    input: JsonObject,
    action: String,
): ToolResult {
    require(action in STACKING_ACTIONS) { "Unsupported stacking action." }
    return success(CanvasToolConstants.TOOL_ID, applyEdit(selectionEdit(input).with("stackingAction", JsonPrimitive(action)).toString()))
}

internal fun CanvasToolPort.moveLayers(input: JsonObject): ToolResult {
    val layerMove =
        buildJsonObject {
            put("beforeFigureId", input.string("beforeFigureId"))
        }
    return success(
        CanvasToolConstants.TOOL_ID,
        applyEdit(selectionEdit(input).with("layerMove", layerMove).toString()),
    )
}

internal fun CanvasToolPort.setLayerName(input: JsonObject): ToolResult {
    val id = input.string("figureId") ?: error("Provide the stable figureId returned by getLayers.")
    val current = Json.parseToJsonElement(snapshot()).jsonObject
    val revision = input["revision"]?.jsonPrimitive?.longOrNull ?: error("Provide the revision returned by get.")
    val documentId = input.string("documentId") ?: error("Provide the documentId returned by get.")
    require(current["revision"]?.jsonPrimitive?.longOrNull == revision && current.string("documentId") == documentId) {
        "Canvas changed. Call get and retry with the current revision, documentId and figureId."
    }
    val figure =
        current["figures"]
            ?.jsonArray
            .orEmpty()
            .firstOrNull { it.jsonObject.string("id") == id }
            ?.jsonObject
    require(figure != null) { "The layer no longer exists. Call getLayers and retry with a current figureId." }
    require(figure["mindMapId"] == null) { "Rename mind-map nodes through their node text; grouped map layers cannot be renamed." }
    val name = input.string("displayName")?.trim()?.takeIf(String::isNotEmpty)
    return success(
        CanvasToolConstants.TOOL_ID,
        applyEdit(
            buildJsonObject {
                put("revision", revision)
                put("documentId", documentId)
                put(
                    "nameChanges",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("figureId", id)
                                name?.let { put("displayName", it) }
                            },
                        )
                    },
                )
            }.toString(),
        ),
    )
}

private fun selectionEdit(input: JsonObject): JsonObject {
    val revision = input["revision"]?.jsonPrimitive?.longOrNull ?: error("Provide the revision returned by get.")
    val documentId = input["documentId"]?.jsonPrimitive?.content ?: error("Provide the documentId returned by get.")
    val ids = selectionIds(input)
    require(ids.isNotEmpty()) { "Provide one or more selectionIds returned by get." }
    return buildJsonObject {
        put("revision", revision)
        put("documentId", documentId)
        put("selectionIds", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
    }
}

private fun selectionIds(input: JsonObject): Set<String> =
    input["selectionIds"]
        ?.jsonArray
        ?.map { it.jsonPrimitive.content }
        ?.toSet()
        .orEmpty()

private val SHAPE_TYPES = setOf("rectangle", "circle")

private fun JsonObject.with(
    key: String,
    value: JsonElement,
): JsonObject =
    buildJsonObject {
        entries.forEach { (entryKey, entryValue) -> put(entryKey, entryValue) }
        put(key, value)
    }

private val STACKING_ACTIONS = setOf("BRING_TO_FRONT", "BRING_FORWARD", "SEND_BACKWARD", "SEND_TO_BACK")
