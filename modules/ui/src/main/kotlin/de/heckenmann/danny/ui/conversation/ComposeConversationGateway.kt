/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.conversation

import de.heckenmann.danny.protocol.CancellationToken
import de.heckenmann.danny.protocol.ConversationHistoryPage
import de.heckenmann.danny.protocol.ConversationMessage
import de.heckenmann.danny.protocol.ConversationPort
import de.heckenmann.danny.protocol.ConversationStreamRequest
import de.heckenmann.danny.protocol.ConversationStreamUpdate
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface ConversationHistoryGateway {
    suspend fun latest(): ConversationHistoryPage

    suspend fun older(offset: Int): ConversationHistoryPage
}

internal interface ConversationMessageGateway {
    suspend fun stream(
        request: ConversationStreamRequest,
        token: CancellationToken,
        onChunk: (ConversationStreamUpdate) -> Unit,
    )

    suspend fun currentHistory(): List<ConversationMessage>
}

internal class ProtocolConversationGateway(
    private val conversationPort: ConversationPort,
) : ConversationHistoryGateway,
    ConversationMessageGateway {
    override suspend fun latest(): ConversationHistoryPage = withContext(Dispatchers.IO) { conversationPort.latest() }

    override suspend fun older(offset: Int): ConversationHistoryPage = withContext(Dispatchers.IO) { conversationPort.older(offset) }

    override suspend fun stream(
        request: ConversationStreamRequest,
        token: CancellationToken,
        onChunk: (ConversationStreamUpdate) -> Unit,
    ) {
        withContext(Dispatchers.IO) { conversationPort.stream(request, token, onChunk) }
    }

    override suspend fun currentHistory(): List<ConversationMessage> = conversationPort.currentHistory()
}
