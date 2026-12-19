/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.agents

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import de.heckenmann.danny.protocol.Agent
import de.heckenmann.danny.protocol.AgentConfig
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.ui.agents.*
import de.heckenmann.danny.ui.application.*
import de.heckenmann.danny.ui.canvas.*
import de.heckenmann.danny.ui.components.*
import de.heckenmann.danny.ui.conversation.*
import de.heckenmann.danny.ui.files.*
import de.heckenmann.danny.ui.modal.*
import de.heckenmann.danny.ui.settings.*
import de.heckenmann.danny.ui.status.*
import de.heckenmann.danny.ui.todo.*
import de.heckenmann.danny.ui.workspace.*

/**
 * Form for creating a persisted sub-agent from the creation dialog.
 *
 * @param agentPort Source of sub-agent persistence
 * @param onCreated Called after the new sub-agent has been persisted
 * @param onCancel Dismisses the creation dialog
 */
@Composable
internal fun SubAgentCreationForm(
    agentPort: AgentPort,
    onCreated: (Agent) -> Unit,
    onCancel: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("") }
    var templateName by remember { mutableStateOf(DEFAULT_AGENT_TEMPLATE) }
    val templateOptions =
        AgentConfig.templates.keys
            .sorted()
            .map { PanelSelectOption(it, it.labelizeEnumName()) }

    ModalDialogLayout(
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = role,
                onValueChange = { role = it },
                label = { Text("Role") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            PanelDropdownField(
                label = "Template",
                selectedValue = templateName,
                options = templateOptions,
                onSelected = { templateName = it },
            )
        },
        footer = {
            modalSecondaryButton(label = "Cancel", onClick = onCancel)
            modalPrimaryButton(
                label = "Create Expert",
                enabled = name.isNotBlank() && role.isNotBlank(),
                onClick = {
                    onCreated(agentPort.create(name.trim(), role.trim(), templateName))
                },
            )
        },
    )
}

internal const val DEFAULT_AGENT_TEMPLATE = "researcher"
