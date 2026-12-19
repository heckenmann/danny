/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import de.heckenmann.danny.protocol.ActivityPort
import de.heckenmann.danny.protocol.ClientImagePort
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.ui.components.LocalClientImagePort
import de.heckenmann.danny.ui.components.LocalConversationPort
import de.heckenmann.danny.ui.conversation.ConversationUiState

/** Installs presentation-scoped conversation/media dependencies and execution actions. */
@Composable
internal fun ConversationPanelProviders(
    conversation: ConversationPort,
    clientImages: ClientImagePort?,
    activity: ActivityPort,
    state: ConversationUiState,
    content: @Composable () -> Unit,
) {
    val cancel = rememberToolCancellation(activity) { state.status = it }
    CompositionLocalProvider(
        LocalConversationPort provides conversation,
        LocalClientImagePort provides clientImages,
        LocalToolLiveSnapshots provides state.liveTools.snapshots,
        LocalToolCancellation provides cancel,
        content = content,
    )
}
