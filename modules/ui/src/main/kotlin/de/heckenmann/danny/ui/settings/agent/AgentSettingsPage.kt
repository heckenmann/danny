/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.settings.agent

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.MainAgentMemoryPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SettingsSection
import de.heckenmann.danny.ui.components.PanelSection
import de.heckenmann.danny.ui.settings.conversationNumberSetting
import de.heckenmann.danny.ui.settings.conversationSettingField
import de.heckenmann.danny.ui.settings.forms.ScopedSettingsForm
import de.heckenmann.danny.ui.settings.navigation.SettingsPageDraft

/** Groups server-owned instructions, durable memory and execution limits outside Conversation. */
@Composable
internal fun AgentSettingsPage(
    settings: SettingsPort,
    memory: MainAgentMemoryPort,
    state: SettingsPageDraft,
    memoryDraft: MainAgentMemoryDraft = remember(memory) { MainAgentMemoryDraft() },
    agents: AgentPort? = null,
    onSaved: () -> Unit,
) {
    ScopedSettingsForm(settings, SettingsSection.AGENT, state, onSaved) { draft, change ->
        PanelSection("Agent instructions") {
            conversationSettingField("Model instruction", "Persistent guidance for Danny, such as language and tone.") {
                OutlinedTextField(
                    value = draft.userModelInstruction,
                    onValueChange = { change(draft.copy(userModelInstruction = it)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Model instruction" },
                )
            }
        }
        MainAgentMemoryEditor(memory, memoryDraft, configuredLimit = state.persisted.value.maxMainAgentMemoryChars)
        if (agents != null) MainAgentToolsSettings(agents)
        PanelSection("Execution") {
            conversationNumberSetting("Parallel Experts", draft.maxParallelSubAgents, "Maximum simultaneous Expert jobs.", 1..20, true) {
                change(draft.copy(maxParallelSubAgents = it))
            }
            conversationNumberSetting(
                "Default tool timeout (seconds)",
                draft.timeoutSeconds,
                "Default duration allowed for a tool call.",
                5..600,
            ) {
                change(draft.copy(timeoutSeconds = it))
            }
            conversationNumberSetting("Startup history", draft.loadLimit, "Conversation messages loaded on startup.", 1..1000) {
                change(draft.copy(loadLimit = it))
            }
            conversationNumberSetting(
                "Main-agent memory limit",
                draft.maxMainAgentMemoryChars,
                "Save a smaller memory document before lowering this limit.",
                1000..100000,
            ) {
                change(draft.copy(maxMainAgentMemoryChars = it))
            }
        }
    }
}
