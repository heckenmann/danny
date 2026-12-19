/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation

import de.heckenmann.danny.protocol.ProviderPort
import de.heckenmann.danny.protocol.SettingsPort
import de.heckenmann.danny.ui.modal.ComposeContentModal
import de.heckenmann.danny.ui.modal.ComposeModal
import de.heckenmann.danny.ui.modal.ComposeModalRequester
import io.mockk.mockk
import org.junit.Test
import kotlin.test.assertTrue

/** Verifies the conversation title action for global provider and model settings. */
class ComposeConversationProviderSettingsTest {
    @Test
    fun `provider settings action requests reusable global settings modal`() {
        var requested: ComposeModal? = null

        openConversationProviderSettings(
            modalRequester = ComposeModalRequester { modal -> requested = modal },
            settingsPort = mockk<SettingsPort>(),
            providerPort = mockk<ProviderPort>(),
            onSettingsChanged = {},
        )

        assertTrue(requested is ComposeContentModal)
    }
}
