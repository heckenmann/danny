/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolDefinition
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.task.TaskContract
import de.heckenmann.danny.task.TaskContractCodec
import de.heckenmann.danny.task.mapToolNames
import kotlinx.serialization.json.Json

/** Registry-backed boundary between model function names and persisted task tool identities. */
internal class TaskContractToolNames(
    private val definitions: () -> List<ToolDefinition>,
) {
    fun decode(text: String): TaskContract {
        require(text.length <= TaskContractCodec.MAX_CHARACTERS) { "Task contract exceeds the size limit" }
        val ids = definitions().associate { it.name to it.id.value }
        return Json
            .decodeFromString<TaskContract>(text)
            .mapToolNames { name ->
                requireNotNull(ids[name]) { "Unknown tool function: $name" }
            }.also(TaskContractCodec::validate)
    }

    fun providerName(id: String): String = definitions().firstOrNull { it.id.value == id }?.name ?: ToolId(id).toReferenceName()
}
