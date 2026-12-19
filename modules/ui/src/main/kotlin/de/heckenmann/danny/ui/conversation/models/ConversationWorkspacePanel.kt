/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.models

import androidx.compose.runtime.Composable
import de.heckenmann.danny.ui.application.ComposePanelServices
import de.heckenmann.danny.ui.conversation.ConversationPanel
import de.heckenmann.danny.ui.settings.navigation.SettingsDestination

/** Owns model state above either lazy or pinned composer so scrolling cannot reload the catalog. */
@Composable
internal fun ConversationWorkspacePanel(services: ComposePanelServices) {
    val models = rememberConversationModelState(services.providers, services.settings)
    ConversationPanel(
        modalRequester = services.modalRequester,
        inFlight = services.inFlight,
        activityPort = services.activity,
        todoPort = services.todos,
        conversationPort = services.conversation,
        suggestionPort = services.conversationSuggestions,
        settingsPort = services.settings,
        clientImagePort = services.clientImagePort,
        providerPort = services.providers,
        modelSelector = { ConversationModelPicker(models) { services.onOpenSettings(SettingsDestination.PROVIDERS) } },
    )
}
