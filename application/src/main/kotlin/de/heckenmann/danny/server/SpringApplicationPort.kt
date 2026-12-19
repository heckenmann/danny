/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.AgentPort
import de.heckenmann.danny.protocol.ApplicationInformationPort
import de.heckenmann.danny.protocol.ApplicationPort
import de.heckenmann.danny.protocol.CanvasPort
import de.heckenmann.danny.protocol.CertificateTrustPort
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationSuggestionPort
import de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.LifecyclePort
import de.heckenmann.danny.protocol.MainAgentMemoryPort
import de.heckenmann.danny.protocol.OnboardingPort
import de.heckenmann.danny.protocol.OpenSourceLicensePort
import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.protocol.SkillPort
import de.heckenmann.danny.protocol.TerminalConsentPort
import de.heckenmann.danny.protocol.TodoPort
import de.heckenmann.danny.protocol.WorkspaceFilePort
import org.springframework.stereotype.Component

/** Spring composition root for the protocol boundary. */
@Component
class SpringApplicationPort(
    override val conversation: ConversationPort,
    override val conversationSuggestions: ConversationSuggestionPort,
    override val todos: TodoPort,
    override val agents: AgentPort,
    override val providers: ProviderPort,
    override val settings: SettingsPort,
    override val openSourceLicenses: OpenSourceLicensePort,
    override val applicationInformation: ApplicationInformationPort,
    override val updates: de.heckenmann.danny.protocol.UpdatePort,
    override val onboarding: OnboardingPort,
    override val mainAgentMemory: MainAgentMemoryPort,
    override val skills: SkillPort,
    override val workspaceFiles: WorkspaceFilePort,
    override val directoryAccess: DirectoryGrantAdministrationPort,
    override val canvas: CanvasPort,
    override val layout: de.heckenmann.danny.protocol.WorkspaceLayoutPort,
    override val activity: ActivityPort,
    override val lifecycle: LifecyclePort,
    private val agentManager: de.heckenmann.danny.agent.AgentManager,
    override val serverTerminalConsent: TerminalConsentPort? = null,
    override val certificates: CertificateTrustPort? = null,
) : ApplicationPort {
    override fun cancelActiveWork() {
        if (lifecycle.closing) {
            agentManager.cancelActiveWork()
        } else {
            agentManager.cancelAllRunningActions()
            agentManager.cancelAllActiveTodos()
        }
    }
}
