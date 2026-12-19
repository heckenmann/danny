/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation

import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import de.heckenmann.danny.ui.settings.forms.ConversationSettingsPage

/** Opens only model context and message-composition preferences from the Conversation header. */
internal fun openConversationProviderSettings(
    modalRequester: ComposeModalRequester,
    settingsPort: SettingsPort,
    providerPort: ProviderPort,
    onSettingsChanged: () -> Unit,
    onManageProviders: () -> Unit = {},
) {
    modalRequester.request(
        ComposeContentModal(title = "Conversation settings") { dismiss ->
            ConversationSettingsPage(settingsPort, providerPort, onSettingsChanged) {
                dismiss()
                onManageProviders()
            }
        },
    )
}
