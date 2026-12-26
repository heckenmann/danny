/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.table

import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract
import de.heckenmann.danny.agent.tools.api.ToolInputField
import kotlinx.serialization.Serializable

/** Column declaration received by the table tool. */
@Serializable
@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.DENY)
internal class WorkspaceTableColumnInput(
    @ToolInputField(description = "Unique display name in the table.", required = true)
    val name: String,
    @ToolInputField(description = "Optional display hint; cells are stored as text.")
    val typeHint: String? = null,
)

/** One input row, using an object so providers can describe the nested cell array. */
@Serializable
@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.DENY)
internal class WorkspaceTableRowInput(
    @ToolInputField(required = true)
    val cells: List<String>,
)

/** One zero-based cell replacement requested by the model. */
@Serializable
@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.DENY)
internal class WorkspaceTableCellInput(
    @ToolInputField(required = true, description = "Zero-based row index.")
    val row: Int,
    @ToolInputField(required = true, description = "Zero-based column index.")
    val column: Int,
    @ToolInputField(required = true, description = "New literal cell value.")
    val value: String,
)
