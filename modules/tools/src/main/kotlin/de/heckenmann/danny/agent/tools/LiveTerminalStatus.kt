/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolResult

/** Keeps the live terminal label consistent with the runtime's canonical outcome code. */
internal fun liveTerminalStatus(result: ToolResult?): String =
    when {
        result?.success == true -> "Completed"
        result?.error?.substringBefore(':') in setOf("TOOL_CANCELLED", "CANCELLED") -> "Cancelled"
        result?.error?.substringBefore(':') in setOf("TOOL_TIMEOUT", "TIMEOUT") -> "Timed out"
        else -> "Failed"
    }
