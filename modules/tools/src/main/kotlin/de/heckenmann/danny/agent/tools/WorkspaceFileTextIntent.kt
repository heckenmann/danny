/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent
import kotlinx.serialization.json.JsonObject

/** Parses a model-requested precondition without implicitly opting in to replacement. */
internal fun textWriteIntent(input: JsonObject): ToolTextWriteIntent =
    when (input.string("writeIntent") ?: workspaceFileInput.default("writeIntent")) {
        "createOnly" -> {
            require(input.string("expectedRevision") == null) { "expectedRevision requires writeIntent replace" }
            ToolTextWriteIntent.CreateOnly
        }
        "replace" -> ToolTextWriteIntent.Replace(input.requiredString("expectedRevision"))
        else -> throw IllegalArgumentException("Invalid text write intent")
    }
