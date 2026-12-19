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
import kotlinx.serialization.json.JsonObject

/**
 * Handles the `captureImage` canvas action, saving a snapshot to the conversation history.
 */
internal object CanvasCapture {
    internal fun captureImage(
        canvas: CanvasToolPort,
        input: JsonObject,
        context: Map<String, Any>,
    ): ToolResult {
        val snapshot = canvas.captureImage(input.string("format") ?: canvasInput.default("format"))
        val messageId =
            canvas.saveCapture(
                context["sessionId"]?.toString()?.ifBlank { null } ?: CanvasToolConstants.MAIN_SESSION_ID,
                snapshot,
                context["requestId"] as? String,
            )
        return success(
            CanvasToolConstants.TOOL_ID,
            "Saved immutable canvas snapshot $messageId to conversation history (${snapshot.format}, ${snapshot.bytes.size} bytes).",
        )
    }
}
