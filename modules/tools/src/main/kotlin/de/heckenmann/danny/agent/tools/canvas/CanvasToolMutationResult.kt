/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.ToolResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Projects the full legacy mutation response into a small stable-ID summary when explicitly requested. */
internal object CanvasToolMutationResult {
    private val json = Json
    private val mutationActions =
        setOf(
            "undo",
            "redo",
            "applyEdit",
            "applyBatch",
            "setStyle",
            "moveLayers",
            "setLayerName",
            "bringToFront",
            "bringForward",
            "sendBackward",
            "sendToBack",
            "clear",
            "drawText",
            "updateText",
            "drawRect",
            "drawLine",
            "editConnector",
            "drawStroke",
            "drawCircle",
            "importSvg",
            "insertImage",
            "moveFigure",
            "resizeFigure",
            "deleteSelectedFigures",
            "openDocument",
            "createMindMap",
            "addMindMapChild",
            "addMindMapSibling",
            "updateMindMapNode",
            "removeMindMapNode",
            "reparentMindMapNode",
            "toggleMindMapCollapsed",
            "relayoutMindMap",
            "clearMindMaps",
        )

    fun supports(action: String): Boolean = action in mutationActions

    fun visibleContentChanged(
        beforeJson: String,
        afterJson: String,
    ): Boolean = visibleFigures(beforeJson) != visibleFigures(afterJson)

    fun compact(
        beforeJson: String,
        afterJson: String,
        original: ToolResult,
    ): ToolResult {
        val before = json.parseToJsonElement(beforeJson).jsonObject
        val after = json.parseToJsonElement(afterJson).jsonObject
        val beforeFigures = before.figuresById()
        val afterFigures = after.figuresById()
        val changedIds = afterFigures.keys.filter { id -> beforeFigures[id] != afterFigures[id] }.sorted()
        val removedIds = (beforeFigures.keys - afterFigures.keys).sorted()
        val affected =
            changedIds.flatMap { id -> listOfNotNull(beforeFigures[id], afterFigures[id]) } +
                removedIds.mapNotNull(beforeFigures::get)
        val bounds =
            if (affected.isEmpty()) {
                null
            } else {
                val left = affected.minOf { it.number("x") }
                val top = affected.minOf { it.number("y") }
                val right = affected.maxOf { it.number("x") + it.number("width") }
                val bottom = affected.maxOf { it.number("y") + it.number("height") }
                buildJsonObject {
                    put("x", left)
                    put("y", top)
                    put("width", right - left)
                    put("height", bottom - top)
                }
            }
        val warnings = runCatching { json.parseToJsonElement(original.content).jsonObject["warnings"]?.jsonArray }.getOrNull()
        val resolvedLocalIds = runCatching { json.parseToJsonElement(original.content).jsonObject["resolvedLocalIds"] }.getOrNull()
        val result =
            buildJsonObject {
                put("revision", after["revision"] ?: error("Canvas snapshot is missing revision."))
                put("documentId", after["documentId"] ?: error("Canvas snapshot is missing documentId."))
                put("changedIds", JsonArray(changedIds.map(::JsonPrimitive)))
                put("removedIds", JsonArray(removedIds.map(::JsonPrimitive)))
                if (bounds != null) put("affectedBounds", bounds)
                if (warnings != null) put("warnings", warnings)
                if (resolvedLocalIds != null) put("resolvedLocalIds", resolvedLocalIds)
            }
        return original.copy(content = result.toString(), data = result)
    }

    private fun JsonObject.figuresById(): Map<String, JsonObject> =
        this["figures"]
            ?.jsonArray
            .orEmpty()
            .map { it.jsonObject }
            .mapNotNull { figure ->
                figure["id"]?.jsonPrimitive?.content?.let { it to figure }
            }.toMap()

    private fun visibleFigures(snapshot: String): List<JsonObject> =
        json
            .parseToJsonElement(snapshot)
            .jsonObject["figures"]
            ?.jsonArray
            .orEmpty()
            .map { element -> JsonObject(element.jsonObject.filterKeys { it != "displayName" }) }

    private fun JsonObject.number(field: String): Double = this[field]?.jsonPrimitive?.doubleOrNull ?: 0.0
}
