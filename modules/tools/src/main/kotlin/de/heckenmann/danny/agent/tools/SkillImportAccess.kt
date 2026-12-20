/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Checks delegated workspace read authority before a skill import can inspect a directory. */
internal fun requireSkillImportAccess(
    context: Map<String, Any>,
    directory: String,
) {
    val workspaceTool = "workspace:file"
    val enabledTools = context["enabledTools"] as? Set<*>
    require(enabledTools?.contains(workspaceTool) == true) {
        "TOOL_ACCESS: Importing a workspace skill requires Workspace Files access."
    }

    val task = context["taskToolAccess"] ?: return
    check(task is TaskToolAccess) { "TOOL_ACCESS: Invalid task authority." }
    // A folder snapshot enumerates descendants. Scoped tasks cannot authorize recursive listing.
    for (action in listOf("list", "readText")) {
        task.requireAllowed(
            workspaceTool,
            buildJsonObject {
                put("action", action)
                put("rootId", "workspace")
                put("path", directory)
            },
        )
    }
}
