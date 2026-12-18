/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField

@ToolInputContract
internal class CanvasQueryInput(
    @ToolInputField(
        description =
            "summary omits content and point arrays; selected returns requested fields; full returns complete fields within output bounds.",
        choices = ["summary", "selected", "full"],
    )
    val detail: String?,
    @ToolInputField(description = "Required for selected detail; figure fields to return.")
    val fields: List<String>?,
    @ToolInputField(description = "Stable figure IDs to include.")
    val ids: List<String>?,
    @ToolInputField(description = "Figure types to include.")
    val types: List<String>?,
    @ToolInputField(description = "Include figures whose names or text contain this value.")
    val nameContains: String?,
    @ToolInputField(description = "Include only selected figures.")
    val selectionOnly: Boolean?,
    @ToolInputField(description = "Include figures intersecting these canvas-space bounds.")
    val filterBounds: CanvasPreviewRegionInput?,
    @ToolInputField(description = "Deterministic ordering.", choices = ["drawOrder", "id"])
    val order: String?,
    @ToolInputField(description = "Page size from 1 to 100.")
    val limit: Int?,
    @ToolInputField(description = "Opaque continuation cursor returned by the previous page.")
    val cursor: String?,
)

@ToolInputContract
internal class CanvasPreviewRegionInput(
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
    @ToolInputField(required = true)
    val width: Double,
    @ToolInputField(required = true)
    val height: Double,
)
