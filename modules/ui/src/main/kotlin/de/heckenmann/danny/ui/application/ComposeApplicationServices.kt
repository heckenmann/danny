/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.application

import androidx.compose.runtime.State
import de.heckenmann.danny.protocol.ClientDirectoryGrantAdministrationPort
import de.heckenmann.danny.protocol.ClientImagePort
import de.heckenmann.danny.protocol.LayoutWindowState
import de.heckenmann.danny.protocol.UpdateStatus
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.settings.navigation.SettingsDestination
import de.heckenmann.danny.ui.settings.navigation.SettingsNavigationState
import de.heckenmann.danny.ui.status.InFlightStateHolder
import de.heckenmann.danny.ui.workspace.ComposeWorkspaceWindow
import de.heckenmann.danny.ui.workspace.ComposeWorkspaceWindowBounds

/** Restores persisted workspace visibility, order, and preferred widths. */
fun restoreWorkspaceWindows(
    defaults: List<ComposeWorkspaceWindow>,
    persisted: List<LayoutWindowState>,
): List<ComposeWorkspaceWindow> {
    if (persisted.isEmpty()) return defaults
    val persistedById = persisted.associateBy { it.id }
    return defaults
        .mapIndexed { defaultIndex, window ->
            val persistedState = persistedById[window.id]
            val width =
                persistedState
                    ?.preferredWidth
                    ?.takeIf { it > 0 }
                    ?.toInt()
                    ?.coerceAtLeast(ComposeWorkspaceWindowBounds.MIN_WIDTH) ?: window.preferredWidth
            window.copy(
                visible = persistedState?.visible ?: window.visible,
                preferredWidth = width,
            ) to (persistedState?.order ?: (Int.MAX_VALUE - defaults.size + defaultIndex))
        }.sortedWith(compareBy({ it.second }, { defaults.indexOf(it.first) }))
        .map { it.first }
}

/** Bundles only transport ports and Compose-owned presentation state. */
data class ComposePanelServices(
    val settings: de.heckenmann.danny.protocol.SettingsPort,
    val openSourceLicenses: de.heckenmann.danny.protocol.OpenSourceLicensePort,
    val applicationInformation: de.heckenmann.danny.protocol.ApplicationInformationPort,
    val updates: de.heckenmann.danny.protocol.UpdatePort,
    val updateState: State<UpdatePresentationState>,
    val onUpdateStateChanged: (UpdatePresentationState) -> Unit,
    val mainAgentMemory: de.heckenmann.danny.protocol.MainAgentMemoryPort,
    val skills: de.heckenmann.danny.protocol.SkillPort,
    val agents: de.heckenmann.danny.protocol.AgentPort,
    val providers: de.heckenmann.danny.protocol.ProviderPort,
    val activity: de.heckenmann.danny.protocol.ActivityPort,
    val workspaceFiles: de.heckenmann.danny.protocol.WorkspaceFilePort,
    val directoryAccess: de.heckenmann.danny.protocol.DirectoryGrantAdministrationPort,
    val canvas: de.heckenmann.danny.protocol.CanvasPort,
    val conversation: de.heckenmann.danny.protocol.ConversationPort,
    val conversationSuggestions: de.heckenmann.danny.protocol.ConversationSuggestionPort,
    val clientImagePort: ClientImagePort,
    val clientDirectoryAccess: ClientDirectoryGrantAdministrationPort,
    val todos: de.heckenmann.danny.protocol.TodoPort,
    val modalRequester: ComposeModalRequester,
    val onSettingsChanged: () -> Unit,
    val onRunOnboarding: () -> Unit,
    val inFlight: InFlightStateHolder,
    val lifecycle: de.heckenmann.danny.protocol.LifecyclePort,
    val settingsNavigation: SettingsNavigationState,
    val onOpenSettings: (SettingsDestination) -> Unit,
    val serverTerminalConsent: de.heckenmann.danny.protocol.TerminalConsentPort? = null,
    val certificates: de.heckenmann.danny.protocol.CertificateTrustPort? = null,
)

/** Presentation state shared by automatic and manually triggered update checks. */
data class UpdatePresentationState(
    val status: UpdateStatus? = null,
    val message: String? = null,
)
