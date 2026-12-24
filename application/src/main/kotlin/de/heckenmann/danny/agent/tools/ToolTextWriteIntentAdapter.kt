/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolTextWriteIntent
import de.heckenmann.danny.protocol.TextFileWriteIntent

internal const val MAX_TOOL_EDITABLE_TEXT_BYTES = 256 * 1024

/** Maps the validated model-facing precondition to the filesystem owner's protocol. */
internal fun ToolTextWriteIntent.toProtocolIntent(): TextFileWriteIntent =
    when (this) {
        ToolTextWriteIntent.CreateOnly -> TextFileWriteIntent.CreateOnly
        is ToolTextWriteIntent.Replace -> TextFileWriteIntent.Replace(expectedRevision)
    }
