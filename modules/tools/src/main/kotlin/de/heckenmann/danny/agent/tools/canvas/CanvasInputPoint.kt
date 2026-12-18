/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools.canvas

import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField

@ToolInputContract
internal class CanvasInputPoint(
    @ToolInputField(required = true)
    val x: Double,
    @ToolInputField(required = true)
    val y: Double,
)
