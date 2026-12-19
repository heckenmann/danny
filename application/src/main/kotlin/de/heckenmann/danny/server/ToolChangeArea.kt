/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.tools.ToolCallEvent
import de.heckenmann.danny.agent.tools.ToolCallPhase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Only fixed labels cross the activity boundary. Reads and unsuccessful calls stay silent. */
internal fun ToolCallEvent.changedArea(): String? {
    if (phase != ToolCallPhase.FINISHED || !result.success) return null
    val action by lazy {
        runCatching {
            Json
                .parseToJsonElement(inputJson)
                .jsonObject["action"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
    }
    return when (toolId) {
        "canvas" ->
            when (action) {
                null, "get" -> null
                "exportPng", "saveDocument" -> "Files"
                "captureImage" -> "Conversation"
                else -> "Canvas".takeIf { result.canvasVisibleChange }
            }
        "todos" ->
            "Todos".takeIf {
                action in
                    setOf("add", "update", "complete", "cancel", "start", "start-all", "stop", "stop-all", "remove", "reorder")
            }
        "skills" -> "Skills".takeIf { action in setOf("create", "update", "delete") }
        "workspace:file" ->
            "Files".takeIf {
                action in
                    setOf(
                        "createDirectory",
                        "writeText",
                        "edit",
                        "copy",
                        "move",
                        "sync",
                        "delete",
                        "deleteDirectory",
                        "renderPdfPage",
                    )
            }
        "workspace:download", "file:write", "file:edit" -> "Files"
        "agent:create", "agent:update", "agent:delete" -> "Subagents"
        "subagents:execution" -> "Subagents".takeIf { action == "pause" || action == "resume" }
        "workspace:layout" -> "Workspace layout".takeIf { action == "set" }
        "memory" -> "Memory".takeIf { action == "edit" }
        "model:selection" -> "Model selection".takeIf { action in setOf("set", "refreshModels") }
        else -> null
    }
}
